package com.github.mytv.music.ui

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionToken
import androidx.room.withTransaction
import com.google.common.util.concurrent.ListenableFuture
import com.github.mytv.music.data.local.DownloadExport
import com.github.mytv.music.data.SettingsBackup
import com.github.mytv.music.data.transfer.TransferReader
import com.github.mytv.music.data.local.DownloadCover
import com.github.mytv.music.data.local.LocalUploadRules
import com.github.mytv.music.AppLog
import com.github.mytv.music.ForegroundActivity
import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.aggregate.AggregateSearchEngine
import com.github.mytv.music.aggregate.AggregateFeedMixer
import com.github.mytv.music.aggregate.AggregateFeedMetadata
import com.github.mytv.music.aggregate.AggregateLane
import com.github.mytv.music.aggregate.AggregateSourceBatch
import com.github.mytv.music.aggregate.aggregateSourceBatches
import com.github.mytv.music.aggregate.Attempt
import com.github.mytv.music.aggregate.Availability
import com.github.mytv.music.aggregate.MatchMethod
import com.github.mytv.music.aggregate.AggregationSettings
import com.github.mytv.music.aggregate.CanonicalCollection
import com.github.mytv.music.aggregate.CanonicalTrack
import com.github.mytv.music.aggregate.CollectionMatcher
import com.github.mytv.music.aggregate.MatchJob
import com.github.mytv.music.aggregate.MatchStrictness
import com.github.mytv.music.data.playlist.OwnPlaylist
import com.github.mytv.music.data.playlist.PlaylistSongHit
import com.github.mytv.music.data.playlist.searchOwnPlaylists
import com.github.mytv.music.data.transfer.PlaylistTransfer
import com.github.mytv.music.aggregate.PlaybackMode
import com.github.mytv.music.aggregate.ProviderSearchState
import com.github.mytv.music.aggregate.ProviderStatus
import com.github.mytv.music.aggregate.Resolution
import com.github.mytv.music.aggregate.SearchScope
import com.github.mytv.music.aggregate.SearchStatus
import com.github.mytv.music.aggregate.SearchUpdate
import com.github.mytv.music.aggregate.SourcePolicy
import com.github.mytv.music.aggregate.SourceResolver
import com.github.mytv.music.aggregate.TrackMatcher
import com.github.mytv.music.aggregate.CurrentQualityResolver
import com.github.mytv.music.aggregate.QualityPickerState
import com.github.mytv.music.aggregate.ResolvedStreamOption
import com.github.mytv.music.aggregate.TrackSource
import com.github.mytv.music.aggregate.availabilityOf
import com.github.mytv.music.data.AppSettings
import com.github.mytv.music.data.AudioQualityNetwork
import com.github.mytv.music.data.EffectiveQualityTracker
import com.github.mytv.music.data.INTERFACE_SCALE_RANGE
import com.github.mytv.music.data.audioQualityNetwork
import com.github.mytv.music.data.resolveAudioQualityPreference
import com.github.mytv.music.data.CachedAccountProfile
import com.github.mytv.music.data.CanonicalSourceEntity
import com.github.mytv.music.data.CanonicalTrackEntity
import com.github.mytv.music.data.DOWNLOAD_ACTIVE
import com.github.mytv.music.data.DOWNLOAD_DONE
import com.github.mytv.music.data.DOWNLOAD_FAILED
import com.github.mytv.music.data.DownloadRecord
import com.github.mytv.music.data.FavoriteSyncIssue
import com.github.mytv.music.data.FavoriteSyncMode
import com.github.mytv.music.data.FavoriteSyncPreference
import com.github.mytv.music.data.FavoriteSyncWrite
import com.github.mytv.music.data.favoriteClassificationAllowed
import com.github.mytv.music.data.favoriteClassificationExcluded
import com.github.mytv.music.data.FavoriteWriteQueue
import com.github.mytv.music.data.canChooseFavoritePlaylist
import com.github.mytv.music.data.favoriteCredentialFingerprint
import com.github.mytv.music.data.favoriteSyncPlaylists
import com.github.mytv.music.data.ListenTaskState
import com.github.mytv.music.data.LibraryPlaylistSort
import com.github.mytv.music.data.native.SodaApplyFreeVipResult
import com.github.mytv.music.data.native.SodaLoginExpiredException
import com.github.mytv.music.data.native.SodaWelfareInfo
import com.github.mytv.music.data.native.SodaProvider
import com.github.mytv.music.data.native.SodaStreaming
import com.github.mytv.music.data.native.SodaWelfare
import com.github.mytv.music.data.bindingTarget
import com.github.mytv.music.data.platformImportMarks
import com.github.mytv.music.data.boundDiff
import com.github.mytv.music.data.prependPlaylistEntries
import com.github.mytv.music.data.CollectionView
import com.github.mytv.music.data.CoverShapeChoice
import com.github.mytv.music.data.LyricsBackgroundMode
import com.github.mytv.music.data.NotificationLyricsMode
import com.github.mytv.music.data.PlaybackIslandMode
import com.github.mytv.music.data.RhythmIntensity
import com.github.mytv.music.data.RemoteShortcut
import com.github.mytv.music.data.RemoteShortcutAction
import com.github.mytv.music.data.TabletopTop
import com.github.mytv.music.data.TvNowPlaying
import com.github.mytv.music.data.TvQrCorner
import com.github.mytv.music.data.TvProgressStyle
import com.github.mytv.music.data.ListeningMode
import com.github.mytv.music.data.MiniPlayerTarget
import com.github.mytv.music.data.Playlist
import com.github.mytv.music.aggregate.TrackNormalizer
import com.github.mytv.music.data.AlbumSummary
import com.github.mytv.music.data.toAlbumSummary
import com.github.mytv.music.ui.artist.ArtistPages
import com.github.mytv.music.ui.artist.ArtistUiState
import com.github.mytv.music.ui.artist.MAX_COLLECTION_PAGES
import com.github.mytv.music.ui.artist.albumIdOf
import com.github.mytv.music.ui.artist.collectionKey
import com.github.mytv.music.ui.artist.hasHeaderInfo
import com.github.mytv.music.ui.artist.mergeAlbumHeader
import com.github.mytv.music.ui.artist.parseCollectionKey
import com.github.mytv.music.ui.artist.pickAlbum
import com.github.mytv.music.ui.artist.pickArtist
import com.github.mytv.music.ui.artist.splitArtistNames
import com.github.mytv.music.ui.library.LibraryPlaylistOrder
import com.github.mytv.music.ui.playlists.ALL_PLAYLIST_SOURCES
import com.github.mytv.music.ui.playlists.AggregateCategory
import com.github.mytv.music.ui.playlists.ProviderCategories
import com.github.mytv.music.ui.playlists.aggregateCategories
import com.github.mytv.music.ui.playlists.aggregateCategoryGroups
import com.github.mytv.music.ui.playlists.listeningModesForSource
import com.github.mytv.music.data.PlaylistCategory
import com.github.mytv.music.data.PlaylistEntity
import com.github.mytv.music.data.PlaylistEntryEntity
import com.github.mytv.music.data.PosterPrefs
import com.github.mytv.music.data.LyricMemoryEntry
import com.github.mytv.music.data.LyricStagePrefs
import com.github.mytv.music.data.LyricTextPrefs
import com.github.mytv.music.data.LyricFontPrefs
import com.github.mytv.music.data.ProviderInfo
import com.github.mytv.music.data.playreport.PlayEndReason
import com.github.mytv.music.data.playreport.PlayFrame
import com.github.mytv.music.data.playreport.PlayReportHub
import com.github.mytv.music.data.QRCreateResult
import com.github.mytv.music.data.RepeatMode
import com.github.mytv.music.data.SavedSong
import com.github.mytv.music.data.SavedSongTombstone
import com.github.mytv.music.data.SearchKind
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.stats.ListeningStatsRepository
import com.github.mytv.music.data.stats.ListeningStatsUi
import com.github.mytv.music.data.stats.PlayStatsRecorder
import com.github.mytv.music.data.stats.StatsBrief
import com.github.mytv.music.data.stats.StatsExport
import com.github.mytv.music.data.stats.StatsFormat
import com.github.mytv.music.data.stats.StatsPeriod
import com.github.mytv.music.data.stats.range
import com.github.mytv.music.data.local.LOCAL_SOURCE
import com.github.mytv.music.data.local.LocalLrc
import com.github.mytv.music.data.local.LocalLibrary
import com.github.mytv.music.data.metadata.CommunityMetadata
import com.github.mytv.music.ui.player.LyricFonts
import com.github.mytv.music.ui.player.LYRIC_FONT_PRIMARY
import com.github.mytv.music.overlay.FloatingLyricsService
import com.github.mytv.music.overlay.PlaybackIslandService
import com.github.mytv.music.overlay.PlaybackIslandSupport
import com.github.mytv.music.overlay.clampFloatingLyricsFontScale
import com.github.mytv.music.overlay.floatingIslandRequested
import com.github.mytv.music.data.FloatingLyricsStyle
import com.github.mytv.music.ExternalOpen
import com.github.mytv.music.data.local.LocalPlayable
import com.github.mytv.music.data.local.forStorage
import com.github.mytv.music.data.lx.LxPlatform
import com.github.mytv.music.data.lx.LxSources
import com.github.mytv.music.data.TopList
import com.github.mytv.music.data.TrackOverrideEntity
import com.github.mytv.music.data.native.AppleLyricsConfig
import com.github.mytv.music.data.native.AudioQuality
import com.github.mytv.music.data.native.HttpStreamMeter
import com.github.mytv.music.data.native.KugouProvider
import com.github.mytv.music.data.native.KugouClaimOutcome
import com.github.mytv.music.data.native.KugouRewardResult
import com.github.mytv.music.data.native.KugouWelfare
import com.github.mytv.music.data.native.KugouWelfareInfo
import com.github.mytv.music.data.native.NativeProviders
import com.github.mytv.music.data.native.NetEaseProvider
import com.github.mytv.music.data.native.PlaylistWriteException
import com.github.mytv.music.data.native.PlaylistWriteFailure
import com.github.mytv.music.data.sync.SyncStrategy
import com.github.mytv.music.data.update.UpdatePhase
import com.github.mytv.music.data.update.UpdatePrompt
import com.github.mytv.music.data.update.UpdateUiState
import com.github.mytv.music.data.update.updatePromptFor
import com.github.mytv.music.lyricon.LyriconController
import com.github.mytv.music.lyricon.LyriconMapper
import com.github.mytv.music.lyricon.LyriconTrackInput
import com.github.mytv.music.playback.projectPlaybackPosition
import com.github.mytv.music.superlyric.SuperLyricLoader
import com.github.mytv.music.superlyric.SuperLyricSink
import com.github.mytv.music.superlyric.SuperLyricTrackInput
import com.github.mytv.music.playback.ActualAudioFormat
import com.github.mytv.music.playback.BackgroundFocus
import com.github.mytv.music.playback.AppleWidevineDrmCallback
import com.github.mytv.music.playback.SpotifyWidevineDrmCallback
import com.github.mytv.music.playback.AudioFormatStatus
import com.github.mytv.music.playback.CrossfadeHandoff
import com.github.mytv.music.playback.CrossfadeStatus
import com.github.mytv.music.playback.CrossfadeLyrics
import com.github.mytv.music.playback.MEDIA_EXTRA_ALBUM_KEY
import com.github.mytv.music.playback.MEDIA_EXTRA_DISC
import com.github.mytv.music.playback.MEDIA_EXTRA_DURATION_MS
import com.github.mytv.music.playback.MEDIA_EXTRA_TRACK
import com.github.mytv.music.playback.albumTrackNumber
import com.github.mytv.music.playback.NowPlayingShape
import com.github.mytv.music.playback.MediaOutputRouteMonitor
import com.github.mytv.music.playback.effectiveNotificationLyricsMode
import com.github.mytv.music.playback.resolveBluetoothLyricsMetadata
import com.github.mytv.music.playback.NotificationLyricsMetadata
import com.github.mytv.music.playback.resolveNotificationLyricsMetadata
import com.github.mytv.music.playback.PlaybackService
import com.github.mytv.music.playback.PlaybackSpeed
import com.github.mytv.music.playback.PlaybackOrigin
import com.github.mytv.music.playback.PrefetchRevision
import com.github.mytv.music.playback.SavedCursor
import com.github.mytv.music.playback.SavedPlayback
import com.github.mytv.music.playback.VolumeNormalization
import com.github.mytv.music.playback.shouldAnalyzeForAutomix
import com.github.mytv.music.playback.applyMediaCardFavorite
import com.github.mytv.music.playback.applyMediaCardLyrics
import com.github.mytv.music.widget.PlaybackSnapshot
import com.github.mytv.music.widget.SearchRequest
import com.github.mytv.music.widget.WidgetHub
import com.github.mytv.music.widget.WidgetTarget
import com.github.mytv.music.playback.VolumeNormalizationState
import com.github.mytv.music.recognize.AudioResampler
import com.github.mytv.music.recognize.MicRecorder
import com.github.mytv.music.recognize.NeteaseFingerprinter
import com.github.mytv.music.recognize.RecognitionMerger
import com.github.mytv.music.recognize.RecognitionPhase
import com.github.mytv.music.recognize.RecognitionUiState
import com.github.mytv.music.recognize.RecordedAudio
import com.github.mytv.music.data.ai.AiCandidates
import com.github.mytv.music.data.ai.AiClient
import com.github.mytv.music.data.ai.AiCloudClassifyResult
import com.github.mytv.music.data.ai.AiCloudClassifier
import com.github.mytv.music.data.ai.AiPlaylistInput
import com.github.mytv.music.data.ai.AiSettings
import com.github.mytv.music.data.ai.AiSong
import com.github.mytv.music.data.ai.AiSuggestionException
import com.github.mytv.music.data.ai.undoAiCloudTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import coil3.SingletonImageLoader
import com.github.mytv.music.ui.theme.Appearance
import com.github.mytv.music.ui.theme.BlurMode
import com.github.mytv.music.ui.theme.ColorSource
import com.github.mytv.music.ui.theme.CoverSeedRepository
import com.github.mytv.music.ui.theme.FontScale
import com.github.mytv.music.ui.theme.LayoutMode
import com.github.mytv.music.ui.theme.SchemeStyle
import com.github.mytv.music.ui.theme.isTelevision
import com.github.mytv.music.ui.poster.coverUrlAt
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.time.LocalDate
import java.time.ZoneId

/** 设置里存的是枚举名字；旧数据或空值都回到默认的「推荐」。 */
private fun String?.toPlaylistMode(): PlaylistMode =
    PlaylistMode.entries.firstOrNull { it.name == this } ?: PlaylistMode.Recommend

/**
 * 汽水「天天送会员」的界面状态。任务阈值、完成数、VIP 到期都以服务端为准
 * （见 [com.github.mytv.music.data.native.SodaWelfare]），本机只存加载态。
 */
data class SodaWelfareUi(
    // 首帧当成正在读，入口卡才不会闪一下「获取失败」
    val loading: Boolean = true,
    val applying: Boolean = false,
    /** 是否已登录汽水音乐；未登录时界面引导去扫码。 */
    val loggedIn: Boolean = true,
    val info: SodaWelfareInfo = SodaWelfareInfo(),
    val error: String = "",
)

/**
 * 酷狗概念版「听歌领会员」的界面状态。VIP 生效、到期和领取结果都以服务端为准
 * （见 [com.github.mytv.music.data.native.KugouWelfare]），本机只存加载态和领取态。
 */
data class KugouWelfareUi(
    // 首帧当成正在读，入口卡才不会闪一下「获取失败」
    val loading: Boolean = true,
    val claiming: Boolean = false,
    /** 是否已登录酷狗（概念版）；未登录时界面引导去扫码。 */
    val loggedIn: Boolean = true,
    val info: KugouWelfareInfo = KugouWelfareInfo(),
    /** 今天手动领取的结果，用来在卡片上显示「已领取 / 风控」这类反馈。 */
    val lastClaim: KugouRewardResult? = null,
    val error: String = "",
) {
    /** 今天这一份已经到手：服务端说领过，或者这次手动领成功了。 */
    val todayClaimed: Boolean
        get() = info.todayClaimed || lastClaim?.already == true || lastClaim?.success == true
}

data class MusicUiState(
    val providers: List<ProviderInfo> = emptyList(),
    val providerId: String = "netease",
    val chartsSource: String = "",
    val playlistsSource: String = "",
    /** 冷启动打开的顶层入口（TopTab.route）或整页（player / poster_wall），空表示还没读到设置。 */
    val startupTab: String = "",
    /** 导航栏里隐藏的顶层入口（TopTab.route）。 */
    val hiddenTabs: Set<String> = emptySet(),
    /** 电视遥控器快捷指令。 */
    val remoteShortcuts: List<RemoteShortcut> = emptyList(),
    /** 歌单页上次用的浏览方式；还没读到设置时是默认的「推荐」。 */
    val playlistsMode: PlaylistMode = PlaylistMode.Recommend,
    /** 听歌模式页上次选的分组，空表示「全部」。 */
    val listenGroup: String = "全部",
    val theme: String = "system",
    val appearance: Appearance = Appearance(),
    val lyricsBackground: LyricsBackgroundMode = LyricsBackgroundMode.Ambient,
    val notificationLyricsMode: NotificationLyricsMode = NotificationLyricsMode.Off,
    val floatingLyricsEnabled: Boolean = false,
    val floatingLyricsLocked: Boolean = false,
    val floatingLyricsStyle: FloatingLyricsStyle = FloatingLyricsStyle(),
    val playbackIslandMode: PlaybackIslandMode = PlaybackIslandMode.Off,
    val lyriconProviderEnabled: Boolean = true,
    val lyriconSubscriberEnabled: Boolean = false,
    val superLyricEnabled: Boolean = false,
    /** Apple Music 匿名歌词是否走第三方中转；见 [setThirdPartyLyrics]。 */
    val thirdPartyLyrics: Boolean = true,
    /** 公共歌词 / 封面补全总开关，见 CommunityMetadata。 */
    val metadataFallback: Boolean = true,
    val rhythmIntensity: RhythmIntensity = RhythmIntensity.Standard,
    val coverShape: CoverShapeChoice = CoverShapeChoice.Random,
    val tvAmbientClock: Boolean = true,
    /** 电视播放页数字键按控制条右侧可见按钮的顺序触发；默认开。 */
    val tvPlayerDigitShortcuts: Boolean = true,
    val tvDock: com.github.mytv.music.data.TvDockPrefs = com.github.mytv.music.data.TvDockPrefs(),
    val tabletopTop: TabletopTop = TabletopTop.Lyrics,
    val tvProgressStyle: TvProgressStyle = TvProgressStyle.Flush,
    val tvNowPlaying: TvNowPlaying = TvNowPlaying.Always,
    /** 电视播放时保持屏幕常亮，阻止系统屏保；默认开，见 AppSettings.keepScreenOn。 */
    val keepScreenOn: Boolean = false,
    /** 电视上离开应用后继续播放（后台播放）；默认关，见 AppSettings.tvBackgroundPlay。 */
    val tvBackgroundPlay: Boolean = false,
    /** 电视启动页角落里挂手机点歌二维码的位置。 */
    val tvQrCorner: TvQrCorner = TvQrCorner.None,
    val rhythmOffsetMs: Int = 0,
    val rhythmDebug: Boolean = false,
    val poster: PosterPrefs = PosterPrefs(),
    /** 歌曲列表左右滑（设置 › 滑动操作）。 */
    val swipe: com.github.mytv.music.data.SwipePrefs = com.github.mytv.music.data.SwipePrefs(),
    /** 歌词分享页的选项。 */
    val share: com.github.mytv.music.data.SharePrefs = com.github.mytv.music.data.SharePrefs(),
    /** 全屏歌词动画（模式、自动切换、频谱、各模式设置）。 */
    val lyricStage: LyricStagePrefs = LyricStagePrefs(),
    /** 歌词文字变换（拆单行双语、简转繁、补罗马音）。 */
    val lyricText: LyricTextPrefs = LyricTextPrefs(),
    val lyricFonts: LyricFontPrefs = LyricFontPrefs(),
    val collectionView: CollectionView = CollectionView.List,
    val miniPlayerTarget: MiniPlayerTarget = MiniPlayerTarget.Player,
    /** 播放上报总开关；关掉后不再把播放记录回传给任何平台。 */
    val playReportEnabled: Boolean = true,
    /** 本机听歌统计开关；关掉后不再写新的播放记录，已有记录保留。 */
    val listeningStatsEnabled: Boolean = true,
    /** 酷狗概念版「听歌领会员」是否启动时自动领一天。 */
    val kugouWelfareAuto: Boolean = true,
    val coverSeed: Int = 0,
    val coverSeedUrl: String = "",
    val sleepFade: Boolean = true,
    /** 切歌过渡总开关，见 [AppSettings.crossfadeEnabled]。 */
    val crossfadeEnabled: Boolean = false,
    /** 交叉淡化时长（秒），见 [AppSettings.crossfadeSeconds]。 */
    val crossfadeSeconds: Int = 6,
    /** 上一次自动接歌用了什么接法，或者为什么退回直接切。 */
    val crossfadeReport: com.github.mytv.music.playback.CrossfadeReport? = null,
    /** 播放页上画不画这次过渡，见 [com.github.mytv.music.data.CrossfadeAnimation]。 */
    val crossfadeAnimation: com.github.mytv.music.data.CrossfadeAnimation = com.github.mytv.music.data.CrossfadeAnimation.Ring,
    /** 交叉淡化还是智能过渡，见 [com.github.mytv.music.data.CrossfadeMode]。 */
    val crossfadeMode: com.github.mytv.music.data.CrossfadeMode = com.github.mytv.music.data.CrossfadeMode.Automix,
    val cacheLimitMb: Int = 512,
    /** 边听边存：在线播放到一定进度后自动存进「下载」。 */
    val saveWhileListening: Boolean = false,
    /** 更新检查与下载用哪条 GitHub 线路，见 [com.github.mytv.music.data.GithubMirror]。 */
    val githubMirror: com.github.mytv.music.data.GithubMirror = com.github.mytv.music.data.GithubMirror.Auto,
    val reduceMotion: Boolean = false,
    val volumeNormalization: Boolean = false,
    /** 播放器音量（0..100），独立于系统音量；100 等于不改动，见 [setPlayerVolume]。 */
    val playerVolume: Int = 100,
    /** 播放倍速（0.5–2，1 是原速），见 [setPlaybackSpeed]。 */
    val playbackSpeed: Float = PlaybackSpeed.DEFAULT,
    /** 独占播放：是否申请系统音频焦点，见 [AppSettings.exclusivePlayback]。 */
    val exclusivePlayback: Boolean = true,
    /** 打开 App 时自动接着放上次的位置，见 [AppSettings.autoPlayLast]。 */
    val autoPlayLast: Boolean = false,
    /** 音频输出方式，见 [AppSettings.audioOutputMode]。 */
    val audioOutputMode: com.github.mytv.music.data.AudioOutputMode =
        com.github.mytv.music.data.AudioOutputMode.Auto,
    /** 播放音质偏好（AudioQuality.id）；平台不支持所选档位时按 auto 取。 */
    val audioQuality: String = AudioQuality.Auto.id,
    /** 移动网络单独的音质偏好；空串表示跟随 [audioQuality]。 */
    val audioQualityMobile: String = "",
    val showBottomNav: Boolean = true,
    val cookies: Map<String, String> = emptyMap(),
    val sodaSignerUrl: String = "",
    val sodaSignerToken: String = "",
    val sodaSignerEnabled: Boolean = true,
    val aggregation: AggregationSettings = AggregationSettings(),
    val searchHistory: List<String> = emptyList(),
    val loading: Boolean = false,
    val error: String = "",
    val current: Song? = null,
    val currentTrack: CanonicalTrack? = null,
    val currentSource: TrackSource? = null,
    /** 播放器实际解出的音频格式；开始播放后才有，和 [current] 对不上时界面不采用。 */
    val actualAudio: ActualAudioFormat? = null,
    val playing: Boolean = false,
    val duration: Long = 0,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.Off,
    val queue: List<Song> = emptyList(),
    val canonicalQueue: List<CanonicalTrack> = emptyList(),
    /** 换上一份新队列（play 起播）时加一；队列内挪位、解析地址、听歌模式续一批都不变。海报墙按它重新入场。 */
    val queueId: Int = 0,
    /** 这份播放队列来自哪张歌单；随 QueueStore 一起落盘。 */
    val playbackOrigin: PlaybackOrigin? = null,
    /** 打开来源歌单后要定位的歌曲；requestId 让连续两次定位同一首也能触发滚动。 */
    val locateSongKey: String = "",
    val locateRequestId: Long = 0,
    val lyrics: String = "",
    /** [lyrics] 是哪首歌（Song.key）的；切歌后新歌词取回来之前还是上一首的，和 current 对不上就是还在取。 */
    val lyricsKey: String = "",
    val playerOpen: Boolean = false,
    /** 队列海报墙开着；播放页可以盖在它上面，关掉播放页回到墙。 */
    val posterOpen: Boolean = false,
    /** 正在续流的听歌模式，跟着私有的 activeFeed 走；为空时队列墙按普通队列循环铺。 */
    val listeningFeed: ListeningFeedUi? = null,
    val login: QRCreateResult? = null,
    val loginStatus: String = "",
    val loginProviderId: String = "",
    val accountProfiles: Map<String, AccountProfile> = emptyMap(),
    /**
     * 登录态已失效的平台（汽水扫码会话过期后会出现在这里）：账号卡显示
     * 「登录已过期，请重新扫码」，别让一行「已登录」挂在那儿。
     */
    val loginExpiredProviders: Set<String> = emptySet(),
    val favoriteSync: Map<String, FavoriteSyncPreference> = emptyMap(),
    val favoriteSyncEnabled: Boolean = true,
    val ai: AiSettings = AiSettings(),
    val sourcePickerTrack: CanonicalTrack? = null,
    val sourcePickerQueue: List<CanonicalTrack> = emptyList(),
    val sourcePickerBusy: String = "",
    val sourcePickerError: String = "",
    val sourcePickerInfo: String = "",
    /** 当前歌曲的临时音质；不进入设置、数据库或同步。 */
    val qualityPicker: QualityPickerState = QualityPickerState(),
    val mergeTrack: CanonicalTrack? = null,
    val playbackNotice: String = "",
    val deepLink: String = "",
) {
    /**
     * 播放器真正解出来的那一路（对得上当前歌曲和当前地址）；刚换档、还没解码时为空。
     */
    internal val decodedAudio: ActualAudioFormat?
        get() {
            val song = current ?: return null
            return actualAudio?.takeIf {
                qualityPicker.switchingId.isBlank() && it.mediaId == song.key &&
                    (it.streamUrl.isBlank() || song.url.isBlank() || it.streamUrl == song.url)
            }
        }

    /**
     * 播放页、均衡器页、桌面组件和媒体通知写的音质：只认播放器实际解出的码率。
     * 不用歌曲元数据兜底——平台/洛雪源给的标称格式经常和真正在放的流不一致。
     */
    val playbackQualityLabel: String
        get() = decodedAudio?.label.orEmpty()

    /** 在线、已起播且不是直播时，才能在当前来源里临时切档。 */
    val canSwitchQuality: Boolean
        get() {
            val song = current ?: return false
            val source = currentSource ?: return false
            return song.url.isNotBlank() && currentTrack != null && source.providerId != LOCAL_SOURCE && !song.isLive
        }

    /**
     * 来源胶囊用的平台：先按 [filter] 筛能力，再按设置里的音乐源顺序排（见 [AggregationSettings.priorityFor]）。
     * 没启用的平台排在后面而不是消失——换源、组件配置仍可能用到它们。
     */
    fun sources(filter: (ProviderInfo) -> Boolean): List<ProviderInfo> {
        val order = aggregation.priorityFor(providers.map { it.id }).withIndex()
            .associate { (index, id) -> id to index }
        return providers.filter(filter).sortedBy { order[it.id] ?: Int.MAX_VALUE }
    }
}

/**
 * 绑定歌单在当前账号下能不能改。[supported] 为 false 表示平台没有写接口（仍按老行为编辑即解绑）；
 * [writable] 为 null 表示还没判断出来，先按可写处理，真写失败时再提示。
 */
/** 歌单增删的提示出口：(文字, 是不是失败)。平常就是 [MusicViewModel] 的 message，「加到歌单」面板换成自己收着。 */
internal typealias EditReport = (text: String, error: Boolean) -> Unit

data class BoundPlaylistAccess(
    val supported: Boolean = false,
    val writable: Boolean? = null,
    val reorder: Boolean = false,
    val checking: Boolean = false,
    val checkedAt: Long = 0L,
) {
    val readOnly: Boolean get() = supported && writable == false
}

/**
 * 整个进程只有一份（[MyMusicApp.musicViewModel]）：界面、桌面小组件、播放服务的继续播放都通过它控制播放器，
 * 界面关掉以后组件照样能切歌、续接下一首的解析。
 */
@OptIn(FlowPreview::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class MusicViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MyMusicApp
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val base = MutableStateFlow(MusicUiState())
    private val settingsState = app.settings.state.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        AppSettings(),
    )

    /**
     * DataStore 的第一帧到没到。[settingsState] 带着初始值，所以 [state] 在磁盘那一帧落下来之前
     * 全是默认设置；界面这时候组合会按默认的启动页、主题画一帧再跳走，外壳要等这个变成 true。
     */
    // 聊天内核常驻，不因此让整个播放器界面状态在后台一直订阅。
    internal val classificationSettings = settingsState.map { it.ai }.distinctUntilChanged()
    private val _settingsReady = MutableStateFlow(false)
    // 设置页与媒体卡片共用锁，不能用旧命令的超时回滚覆盖较新的设置。
    // 必须声明在 init 之前：设置已就绪时 startFloatingLyrics 在构造途中就同步走到这里（Main.immediate 不挂起）
    internal val floatingLyricsCommandMutex = Mutex()
    val settingsReady: StateFlow<Boolean> = _settingsReady.asStateFlow()

    /** 这次启动停在哪个入口：[settingsReady] 变 true 之前按磁盘上的设置定好。[state] 走另一条流，那一刻可能还是默认值。 */
    var startupRoute: String = TopTab.Charts.route
        private set

    /** 电视遥控器快捷指令的最新一份；MainActivity 拦遥控器按键时同步读取。 */
    val remoteShortcuts: StateFlow<List<RemoteShortcut>> = settingsState
        .map { it.remoteShortcuts }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private var controller: MediaController? = null
    /**
     * 音质偏好快照：设置加载完成后填入，之后只由 [setAudioQuality] 更新。
     * 网络回调靠它判断，避免 StateFlow 还没回流时读到启动默认值。
     */
    @Volatile private var audioQualitySettings: AppSettings = AppSettings()
    /** 上次算出的生效音质；设置加载完成后建立基线，网络/偏好变化靠它判断是否要作废待播地址。 */
    private val qualityTracker = EffectiveQualityTracker { effectiveAudioQuality() }
    private var connectivityManager: ConnectivityManager? = null

    /**
     * 网络切换（Wi-Fi ⇄ 移动网络）只影响下一次取流：当前正在放的这首不重开，
     * 队列里预解析的地址作废，下一首按新网络对应的偏好重新解析。
     */
    private val qualityNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = scheduleQualityNetworkCheck()

        override fun onLost(network: Network) = scheduleQualityNetworkCheck()

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
            scheduleQualityNetworkCheck()
    }

    /** 交叉淡化：已经提前解析过的下一首（下标 + 曲目 id），同一首不重复解析。 */
    private var prefetchIndex = -1
    private var prefetchKey = ""
    /** 上一次解析的时间：失败后隔几秒再试，别每轮进度都重来一遍。 */
    private var prefetchAt = 0L
    /** 正在跑的预解析任务：洛雪慢的时候解析要十几秒，别每 4 秒再叠一个并发请求上去。 */
    private var prefetchJob: Job? = null
    /** 在途预取的代次；网络/音质/队列尾部变化时作废，晚到的旧结果不能写回。 */
    private val prefetchRevision = PrefetchRevision()
    /** 已经交给离线分析的下一首，别每 100ms 重复请求。 */
    private var analysisRequested = ""
    /** 当前这首也要分析：第一首的接法同样需要它。 */
    private var analysisCurrentRequested = ""
    /**
     * 自动接歌预取的下一首歌词（Song.key → 取词任务）：换页点上 [loadLyrics] 直接拿，不用等网络。
     * 只留一份，预取再下一首时换掉。
     */
    private var lyricsPrefetch: Pair<String, Deferred<FetchedLyrics>>? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val connected = MutableStateFlow<MediaController?>(null)
    private var progressJob: Job? = null

    /**
     * 从磁盘接上的队列：界面和组件能看到这首、听到哪儿，播放器里还是空的。按播放时才解析这一首的地址装进播放器，
     * 免得一启动就去请求地址；系统媒体控件、蓝牙耳机的继续播放走 [buildResumption]。
     */
    private var dormant: SavedPlayback? = null
    private var restoreJob: Deferred<Unit>? = null

    /** 本次是全新启动，队列从磁盘接上后是否自动开播；还要看磁盘上的 [autoPlayLastOnDisk]。 */
    private var autoPlayOnLaunch = false
    private var autoPlayLastOnDisk = false
    private var autoPlayLaunchJob: Job? = null

    /** 这次全新启动是从桌面图标进来的（不是通知栏、小组件、打开文件）：进程还活着时也照「启动时自动播放」接着放。 */
    private var launchedFromLauncher = false

    /** 全新启动选的是「播放页 / 海报墙」时的落点：等磁盘上的队列恢复完再盖上；空表示不盖。 */
    private var launchOverlay: StartupPage? = null
    private var launchRestoreSettled = false

    /** 用户在退出弹窗里选了后台播放；许可覆盖尚未完成的恢复，下次回前台失效。 */
    private var allowBackgroundUntilForeground = false
    private var tvInBackground = false
    private var tvHasForegrounded = false

    /** 电视后台播放时放开音频焦点（[BackgroundFocus.relax]）的那一刻；刚放开那一下被抢焦点暂停的要补播。 */
    private var tvFocusRelaxedAt = 0L

    /**
     * 播放是被系统打断的（离开应用时自动暂停、屏保期间别的声音抢了焦点），回到前台要接着放；
     * 用户自己按的暂停、睡眠定时、队列播完都不算，见 [onPlayWhenReadyChanged]。
     */
    private var interruptedBySystem = false

    /** 自己刚调的 pause（离开应用自动暂停）：别被 onPlayWhenReadyChanged 当成用户按的暂停清掉账。 */
    private var autoPauseInFlight = false

    /** 界面（MainActivity）打开过。组件、系统媒体控件拉起进程时不读榜单、不检查更新，等界面真正打开。 */
    private val uiLaunched = MutableStateFlow(false)

    /** 播放进度锚点：只在播放 / 暂停、跳转、切歌时更新，组件按它推算进度，不跟着 100ms 的进度流刷新。 */
    private val anchor = MutableStateFlow(PositionAnchor())

    private data class PositionAnchor(
        val key: String = "",
        val positionMs: Long = 0L,
        val at: Long = 0L,
        val speed: Float = 1f,
    )

    private val _widgetTarget = MutableStateFlow<WidgetTarget?>(null)

    /** 组件点开 App 时要去的页面；界面消费后清空（冷启动时界面还没订阅，所以不用一次性事件流）。 */
    val widgetTarget: StateFlow<WidgetTarget?> = _widgetTarget.asStateFlow()
    private val _lyricsView = MutableStateFlow(false)

    /** 打开播放页时直接切到歌词视图（组件的歌词区域）。 */
    val lyricsViewRequest: StateFlow<Boolean> = _lyricsView.asStateFlow()
    private val _searchRequest = MutableStateFlow<SearchRequest?>(null)
    val searchRequest: StateFlow<SearchRequest?> = _searchRequest.asStateFlow()
    private var loginJob: Job? = null
    private var aggregateSearchJob: Job? = null
    private var searchSuggestJob: Job? = null
    private var hotSearchJob: Job? = null
    private var hotKeywordsLoadedAt = 0L
    private var aggregateSearchGeneration = 0
    private var collectionSearchJob: Job? = null
    private var collectionSearchGeneration = 0
    private var playlistSearchJob: Job? = null
    private var playlistSearchGeneration = 0
    private var chartsGeneration = 0
    private var playlistsGeneration = 0
    private var categoryGeneration = 0
    private var listenGeneration = 0

    /** 全音源分类列表：按来源缓存成功结果，单个来源重试后只重算汇总，已成功的来源不重复请求。 */
    private val crossCategorySources = mutableMapOf<String, ProviderCategories>()
    /** 全音源聚合分类的分页/刷新代次；换分类或重拉分类列表时加一，旧来源请求回来直接丢弃。 */
    private var aggregateCategoryGeneration = 0
    /** 全音源听歌模式的加载代次。 */
    private var crossListenGeneration = 0

    /** 正在播放的听歌模式；非空时播放器在队列尾部自动续一批。换了就同步给界面（海报墙的带状排法）。 */
    private var activeFeed: ActiveFeed? = null
        set(value) {
            field = value
            publishFeed()
        }

    private data class ActiveFeed(
        val providerId: String,
        val mode: ListeningMode,
        val cookie: String,
        var appending: Boolean = false,
    )
    private class AggregateActiveFeed(
        initialSelection: Map<String, List<String>>,
        initialWeights: Map<String, Int>,
        // 恢复上次队列时复用原会话 id，旧尾部才能继续被识别。
        val id: String = java.util.UUID.randomUUID().toString(),
    ) {
        var selection: Map<String, List<String>> = initialSelection
        var weights: Map<String, Int> = initialWeights
        val playedTrackIds = mutableSetOf<String>()
        val manualTrackIds = mutableSetOf<String>()
        val attemptedStartKeys = mutableSetOf<String>()
        var lastExtensionTrackId: String? = null
    }
    private var aggregateActiveFeed: AggregateActiveFeed? = null
    private var aggregateFeedJob: Job? = null
    /** 权重连点时只留最后一次请求，避免每按一档都重取全部来源。 */
    private var aggregateWeightJob: Job? = null
    /** 本进程内主动结束过漫游；队列里残留的聚合歌不再被目录刷新重新接上。 */
    private var aggregateStopped = false
    private var aggregatePreference: Map<String, List<String>>? = null
    private var aggregateWeights: Map<String, Int> = emptyMap()
    /** 从单平台切到全音源前记住的页签；返回单平台时恢复。 */
    private var singleSourcePlaylistMode: PlaylistMode? = null
    private var playbackStartGeneration = 0L

    private data class QualitySwitch(
        val player: MediaController,
        val queueId: Int,
        val index: Int,
        val mediaId: String,
        val sourceKey: String,
        val previous: ResolvedStreamOption,
        val target: ResolvedStreamOption,
        val previousSource: TrackSource,
        val targetSource: TrackSource,
        val previousSong: Song,
        val targetSong: Song,
        val positionMs: Long,
        var rollingBack: Boolean = false,
    )

    private data class QualityReplacement(
        val queueId: Int,
        val index: Int,
        val mediaId: String,
        val expiresAt: Long,
    )

    private var qualityReplacement: QualityReplacement? = null
    private var qualityResolveJob: Job? = null
    private var qualitySwitchJob: Job? = null
    private var qualitySwitchInFlight: QualitySwitch? = null
    private var failoverInProgress = false

    /** 正在跑的换源重试；换了整份队列就取消，不然它占着 [failoverInProgress]，新队列的播放错误全被忽略。 */
    private var failoverJob: Job? = null

    /** 本轮播放里已经试过并失败的平台（按曲目）：换源重试要累积排除，不然会在两个源之间来回切。 */
    private val failoverExcluded = mutableMapOf<String, MutableSet<String>>()
    private var updateDownloadJob: Job? = null
    private var pendingUpdateInstall = false
    private var installLaunching = false
    private var installPermissionAttempts = 0
    private var lastUpdateAttemptAt = 0L
    private var splitOverrideKeys: Set<String> = emptySet()
    private var mergeTargets: Map<String, String> = emptyMap()
    private var aggregateSongs: Map<String, List<Song>> = emptyMap()
    private val pinnedProviders = mutableMapOf<String, String>()
    /** 本次队列实际解析出的来源；洛雪是组合源，不能只靠歌曲 key 反查原生平台。 */
    private val resolvedSources = mutableMapOf<String, TrackSource>()
    /** 预解析得到的提示，等这首真正切到前台时再显示。 */
    private val prefetchedNotices = mutableMapOf<String, String>()
    private val aggregateDao = app.database.aggregate()
    private val libraryDao = app.database.library()

    private val _charts = MutableStateFlow(ChartsUiState())
    val chartsState: StateFlow<ChartsUiState> = _charts
    private val _playlists = MutableStateFlow(PlaylistsUiState())
    val playlistsState: StateFlow<PlaylistsUiState> = _playlists
    private val _search = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _search
    private val _collection = MutableStateFlow(CollectionUiState())
    val collectionState: StateFlow<CollectionUiState> = _collection
    private val _librarySearch = MutableStateFlow(LibrarySearchUiState())
    val librarySearch: StateFlow<LibrarySearchUiState> = _librarySearch
    private var librarySearchGeneration = 0
    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 12)
    val events = _events.asSharedFlow()

    private val _accountProfiles = MutableStateFlow<Map<String, AccountProfile>>(emptyMap())
    val accountProfiles: StateFlow<Map<String, AccountProfile>> = _accountProfiles
    private val accountInfoJobs = ConcurrentHashMap<String, Job>()
    /**
     * 账号资料读取失败且原因是登录态失效的平台（汽水扫码会话几天后就会过期）。
     * 设置页的账号卡据此显示「登录已过期，请重新扫码」；重新登上或换 Cookie 后清除。
     */
    private val _loginExpired = MutableStateFlow<Set<String>>(emptySet())
    /** 上次成功拉到的账号资料（落盘那份），用来判断要不要重新拉；内存里留一份不反复读盘。 */
    private var accountProfileCache: Map<String, CachedAccountProfile> = emptyMap()

    // 播放进度单独成流：每 100ms 更新一次，放在 MusicUiState 里会让所有页面跟着重组
    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position

    private val lyricon = LyriconController(application)
    internal val lyriconSubscription = lyricon.subscription

    // SuperLyricApi 4.0 要求 Android 8.0；低版本只保留接口类型，不加载 AAR 实现。
    private val superLyric: SuperLyricSink? = SuperLyricLoader.createIfSupported()
    private val flymeLyrics = app.flymeStatusBarLyrics

    val syncState = app.sync.state
    val syncEvents = app.sync.events
    val updateState = app.update.state
    // 下载进度独立读取，版本、按钮和设置摘要不随每个进度更新重组。
    val updateDetails = updateState.map { it.copy(progress = 0f) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), updateState.value.copy(progress = 0f))
    val equalizerState = app.equalizer.state
    val sleepTimer = app.sleepTimer.state

    /** 「天天听歌」的本机听歌计时，只给汽水的任务进度当个参考。 */
    val listenTaskState: StateFlow<ListenTaskState> = app.listenTasks.state
        .stateIn(viewModelScope, SharingStarted.Eagerly, ListenTaskState())
    /** 汽水音乐「天天送会员」：服务端的任务状态和免费 VIP 领取。 */
    private val _sodaWelfare = MutableStateFlow(SodaWelfareUi())
    val sodaWelfare: StateFlow<SodaWelfareUi> = _sodaWelfare.asStateFlow()
    private var sodaWelfareJob: Job? = null

    /** 还没读过服务端（statusCode 还是初值）时读一次，已读过就不重复请求。 */
    fun ensureSodaWelfareLoaded() {
        if (_sodaWelfare.value.info.statusCode < 0) refreshSodaWelfare()
    }

    /** 酷狗概念版「听歌领会员」：服务端的 VIP 状态和领取。 */
    private val _kugouWelfare = MutableStateFlow(KugouWelfareUi())
    val kugouWelfare: StateFlow<KugouWelfareUi> = _kugouWelfare.asStateFlow()
    private var kugouWelfareJob: Job? = null

    /** 和汽水一样：只在没读过时请求，进「我的」页调。 */
    fun ensureKugouWelfareLoaded() {
        if (_kugouWelfare.value.info.status < 0) refreshKugouWelfare()
    }

    private val _recognition = MutableStateFlow(RecognitionUiState())
    val recognitionState: StateFlow<RecognitionUiState> = _recognition
    private var recognitionJob: Job? = null
    private val neteaseFingerprinter by lazy { NeteaseFingerprinter(app) }
    private val neteaseMatcher = NativeProviders.get("netease") as? NetEaseProvider
    private val kugouMatcher = NativeProviders.get("kugou") as? KugouProvider

    private val volumeNormalizationObserver = viewModelScope.launch {
        combine(settingsState, base) { settings, ui ->
            settings.volumeNormalization to ui.current
        }.distinctUntilChanged().collect { (enabled, song) ->
            VolumeNormalizationState.update(
                enabled = enabled,
                gainDb = if (enabled) VolumeNormalization.gainDb(song) else 0f,
                key = song?.key,
                fallback = enabled && !VolumeNormalization.hasMetadata(song),
            )
        }
    }

    private val chartCache = mutableMapOf<String, CachedCharts>()
    private val recommendationCache = mutableMapOf<String, CachedRecommendations>()
    private val categoryCache = mutableMapOf<String, CachedCategory>()

    val favorites: StateFlow<List<SavedSong>> = app.database.dao().songs("favorite")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val history: StateFlow<List<SavedSong>> = app.database.dao().songs("history")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    // 一直订阅：界面没打开时组件在后台起播，也要能找到已下载的本地文件
    val downloads: StateFlow<List<DownloadRecord>> = app.database.dao().downloads()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val libraryPlaylistOrder: StateFlow<LibraryPlaylistOrder> = settingsState.map { settings ->
        LibraryPlaylistOrder(
            sort = settings.libraryPlaylistSort,
            reversed = settings.libraryPlaylistReversed,
            lastPlayedAt = settings.libraryPlaylistLastPlayed,
        )
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryPlaylistOrder())

    val localPlaylists: StateFlow<List<LocalPlaylistSummary>> =
        combine(libraryDao.playlists(), libraryDao.entryCounts()) { playlists, counts ->
            val countMap = counts.associate { it.playlistId to it.total }
            playlists.map { playlist ->
                LocalPlaylistSummary(
                    id = playlist.id,
                    name = playlist.name,
                    trackCount = countMap[playlist.id] ?: 0,
                    updatedAt = playlist.updatedAt,
                    dirty = playlist.dirty,
                    linkProvider = playlist.linkProvider,
                    linkId = playlist.linkId,
                    linkCover = playlist.linkCover,
                    linkSyncedAt = playlist.linkSyncedAt,
                    createdAt = playlist.createdAt,
                )
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** 自建歌单的封面拼贴：每个歌单取前 4 首有封面的歌；绑定的歌单把平台封面排在最前。 */
    val localPlaylistCovers: StateFlow<Map<String, List<String>>> = localPlaylists
        .map { list ->
            list.associate { summary ->
                val entryCovers = libraryDao.entriesOnce(summary.id).asSequence()
                    .mapNotNull { entry -> runCatching { json.decodeFromString<Song>(entry.payload).cover }.getOrNull() }
                    .filter { it.isNotBlank() }
                summary.id to (listOfNotNull(summary.linkCover.takeIf { it.isNotBlank() }) + entryCovers).take(4)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val state: StateFlow<MusicUiState> = combine(
        base,
        settingsState,
        _accountProfiles,
        _loginExpired,
        com.github.mytv.music.playback.CrossfadeStatus.report,
    ) { ui, settings, profiles, loginExpired, report ->
        ui.copy(
            crossfadeReport = report,
            loginExpiredProviders = loginExpired,
            providerId = settings.provider,
            chartsSource = settings.chartsSource,
            playlistsSource = settings.playlistsSource,
            startupTab = settings.startupTab,
            hiddenTabs = settings.hiddenTabs,
            remoteShortcuts = settings.remoteShortcuts,
            playlistsMode = settings.playlistsMode.toPlaylistMode(),
            listenGroup = settings.listenGroup.ifBlank { "全部" },
            theme = settings.theme,
            appearance = settings.toAppearance(),
            lyricsBackground = settings.lyricsBackground,
            notificationLyricsMode = settings.notificationLyricsMode,
            floatingLyricsEnabled = settings.floatingLyricsEnabled,
            floatingLyricsLocked = settings.floatingLyricsLocked,
            floatingLyricsStyle = settings.floatingLyricsStyle,
            playbackIslandMode = settings.playbackIslandMode,
            lyriconProviderEnabled = settings.lyriconProviderEnabled,
            lyriconSubscriberEnabled = settings.lyriconSubscriberEnabled,
            superLyricEnabled = settings.superLyricEnabled,
            thirdPartyLyrics = settings.thirdPartyLyrics,
            metadataFallback = settings.metadataFallback,
            rhythmIntensity = settings.rhythmIntensity,
            coverShape = settings.coverShape,
            tvAmbientClock = settings.tvAmbientClock,
            tvPlayerDigitShortcuts = settings.tvPlayerDigitShortcuts,
            tvDock = settings.tvDock,
            tabletopTop = settings.tabletopTop,
            tvProgressStyle = settings.tvProgressStyle,
            tvNowPlaying = settings.tvNowPlaying,
            keepScreenOn = settings.keepScreenOn,
            tvBackgroundPlay = settings.tvBackgroundPlay,
            tvQrCorner = settings.tvQrCorner,
            rhythmOffsetMs = settings.rhythmOffsetMs,
            rhythmDebug = settings.rhythmDebug,
            poster = settings.poster,
            swipe = settings.swipe,
            share = settings.share,
            lyricStage = settings.lyricStage,
            lyricText = settings.lyricText,
            lyricFonts = settings.lyricFonts,
            collectionView = settings.collectionView,
            miniPlayerTarget = settings.miniPlayerTarget,
            playReportEnabled = settings.playReportEnabled,
            listeningStatsEnabled = settings.listeningStatsEnabled,
            kugouWelfareAuto = settings.kugouWelfareAuto,
            sleepFade = settings.sleepFade,
            crossfadeEnabled = settings.crossfadeEnabled,
            crossfadeSeconds = settings.crossfadeSeconds,
            crossfadeAnimation = com.github.mytv.music.data.CrossfadeAnimation.entries
                .firstOrNull { it.name == settings.crossfadeAnimation }
                ?: com.github.mytv.music.data.CrossfadeAnimation.Ring,
            crossfadeMode = com.github.mytv.music.data.CrossfadeMode.entries
                .firstOrNull { it.name == settings.crossfadeMode }
                ?: com.github.mytv.music.data.CrossfadeMode.Automix,
            // -1 是没设置过、用设备默认；0 是用户关掉了缓存，原样带到界面上
            cacheLimitMb = settings.cacheLimitMb.let { if (it < 0) app.defaultCacheLimitMb() else it },
            saveWhileListening = settings.saveWhileListening,
            githubMirror = settings.githubMirror,
            reduceMotion = settings.reduceMotion,
            volumeNormalization = settings.volumeNormalization,
            playerVolume = settings.playerVolume,
            playbackSpeed = settings.playbackSpeed,
            exclusivePlayback = settings.exclusivePlayback,
            autoPlayLast = settings.autoPlayLast,
            audioOutputMode = settings.audioOutputMode,
            audioQuality = settings.audioQuality,
            audioQualityMobile = settings.audioQualityMobile,
            showBottomNav = settings.showBottomNav,
            cookies = settings.cookies,
            sodaSignerUrl = settings.sodaSignerUrl,
            sodaSignerToken = settings.sodaSignerToken,
            sodaSignerEnabled = settings.sodaSignerEnabled,
            aggregation = settings.aggregation,
            searchHistory = settings.searchHistory,
            accountProfiles = profiles,
            favoriteSync = settings.favoriteSync,
            favoriteSyncEnabled = settings.favoriteSyncEnabled,
            ai = settings.ai,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MusicUiState())

    private val searchEngine = AggregateSearchEngine(
        repository = app.repository,
        cookies = { settingsState.value.cookies },
        settings = { settingsState.value.aggregation },
        splitOverrides = { splitOverrideKeys },
        mergeOverrides = { mergeTargets },
        // music.op.wiki 一次搜索要等 MHub 去各上游平台检索，冷缓存单平台就可能 5 秒
        timeoutOverridesMs = mapOf("mhub" to 15_000),
    )
    private val resolver = SourceResolver(
        repository = app.repository,
        cookies = { settingsState.value.cookies },
        settings = { settingsState.value.aggregation },
        workDir = { app.cacheDir },
        quality = { effectiveAudioQuality() },
    )
    private val qualityResolver = CurrentQualityResolver(
        repository = app.repository,
        cookies = { settingsState.value.cookies },
        workDir = { app.cacheDir },
        meter = HttpStreamMeter,
    )
    private val matchJob = MatchJob(
        repository = app.repository,
        cookies = { settingsState.value.cookies },
        dao = aggregateDao,
        settings = { settingsState.value.aggregation },
    )

    private val coverSeeds = CoverSeedRepository(application, SingletonImageLoader.get(application))

    /** 媒体当前实际走的输出：蓝牙歌词只在确认走蓝牙音频时发布，断开或切回手机立即还原。 */
    private val mediaOutputRoute = MediaOutputRouteMonitor(application)

    // ---------------- 听歌统计 ----------------
    private val playStatsDao = app.database.playStats()
    private val statsZone: ZoneId = ZoneId.systemDefault()
    private val playStats = PlayStatsRecorder(playStatsDao, viewModelScope, json) {
        settingsState.value.listeningStatsEnabled
    }
    private val _listeningStats = MutableStateFlow(ListeningStatsUi())
    val listeningStats: StateFlow<ListeningStatsUi> = _listeningStats.asStateFlow()
    private var listeningStatsJob: Job? = null

    private val statsTodayRange = StatsPeriod.Today.range(statsZone)
    private val statsWeekRange = StatsPeriod.Week.range(statsZone)
    val statsBrief: StateFlow<StatsBrief> = combine(
        playStatsDao.totalMsFlow(statsTodayRange.from, statsTodayRange.to),
        playStatsDao.totalMsFlow(statsWeekRange.from, statsWeekRange.to),
    ) { today, week -> StatsBrief(today, week) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, StatsBrief())

    init {
        viewModelScope.launch(Dispatchers.IO) { runCatching { playStatsDao.pruneInaudible() } }
        // 绑定歌单的镜像曲目不再进同步文件：同步落地后发现新绑定/过期，就从平台补拉一次
        app.sync.onBoundPlaylistsStale = { refreshStaleBoundPlaylists() }
        registerQualityNetworkCallback()
        val downloadsAtStart = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            // 「下载中」只活在当前进程：上次进程被杀留下的记录永远等不到「已完成」，
            // 启动时连同半截文件一起清掉。只清本进程创建之前留下的，避免误删刚点的下载。
            runCatching {
                val dao = app.database.dao()
                dao.downloads().first()
                    .filter { it.state == DOWNLOAD_ACTIVE && it.updatedAt < downloadsAtStart }
                    .forEach { record ->
                        File(record.path).delete()
                        File("${record.path}.part").delete()
                        dao.deleteDownload(record.key)
                    }
            }
        }
        viewModelScope.launch {
            // 等磁盘上真正那一帧设置：失败也要放行，不能把界面关在门外
            val settings = runCatching { app.settings.state.first() }.getOrNull()
            // 先填音质偏好快照再建基线：首次切网要按已加载的真实偏好判断，不能拿启动默认值比较
            audioQualitySettings = settings ?: AppSettings()
            qualityTracker.sync(effectiveAudioQuality())
            // null 才用动态默认值，空对象是用户已经关掉全部来源。
            aggregatePreference = settings?.aggregateListenSources?.let(::parseAggregateSources)
            // 旧版本没有权重键：保留来源选择，权重全部按普通处理。
            aggregateWeights = settings?.aggregateListenWeights?.let { raw ->
                runCatching { json.decodeFromString<Map<String, Int>>(raw) }.getOrNull()
            }.orEmpty()
            publishAggregateSelection()
            updateAggregateListen { it.copy(settingsReady = true) }
            AppleLyricsConfig.configure(settingsState.value.thirdPartyLyrics)
            startupRoute = startupTabFor(settings?.startupTab, settings?.hiddenTabs.orEmpty()).route
            _settingsReady.value = true
        }
        // 酷狗概念版「听歌领会员」：进程里第一次拿到设置就试着把今天那一份领了，
        // 同一天只试一次；领不到就等用户手动点，见 autoClaimKugouWelfareIfNeeded
        viewModelScope.launch { autoClaimKugouWelfareIfNeeded() }
        viewModelScope.launch {
            app.settings.state.first()
            LxSources.records.collect { records ->
                if (records.none { it.enabled }) return@collect
                val current = settingsState.value.aggregation
                // 导入了第一个脚本就自动启用；用户手动关过（lxDismissed）就不再擅自打开。
                if (LxPlatform.PROVIDER_ID !in current.enabledProviders && !current.lxDismissed) {
                    app.settings.saveAggregation(
                        current.copy(
                            lxDismissed = false,
                            enabledProviders = current.enabledProviders + LxPlatform.PROVIDER_ID,
                        ),
                    )
                }
            }
        }
        startLyricon()
        startSuperLyric()
        startFloatingLyrics()
        startPlaybackIsland()
        viewModelScope.launch {
            // 路由变化（连上/断开蓝牙、在系统里切回扬声器）或改了歌词显示方式：暂停中没有进度 tick 也要立即刷新
            combine(
                settingsState.map { it.notificationLyricsMode }.distinctUntilChanged(),
                mediaOutputRoute.route,
            ) { _, _ -> Unit }.collect {
                // 用播放器的当前进度，别把暂停前的外推值当成这一句
                syncNotificationLyrics(controller?.currentPosition?.coerceAtLeast(0) ?: _position.value)
            }
        }
        viewModelScope.launch {
            // 冷启动先把上次存下来的账号资料铺上：等各平台用户信息接口返回之前，
            // 账号卡片已经有头像和昵称可看，不然每次开 App 都要空一会儿
            accountProfileCache = app.accountProfiles.snapshot()
            _accountProfiles.update { current ->
                current + accountProfileCache.values.associateBy { it.providerId }
                    .mapValues { (id, cached) -> AccountProfile(id, cached.nickname, cached.avatar, cached.detail) }
            }
        }
        viewModelScope.launch {
            app.subsonic.revision.collect {
                resolver.clearCache()
                searchEngine.clearCache()
                val providers = runCatching { app.repository.providers() }.getOrDefault(emptyList())
                base.value = base.value.copy(providers = providers)
            }
        }
        viewModelScope.launch {
            settingsState.map { it.cookies }.distinctUntilChanged().collect { cookies ->
                cookies.forEach { (id, cookie) ->
                    if (cookie.isBlank()) {
                        accountInfoJobs.remove(id)?.cancel()
                        _accountProfiles.update { it - id }
                        _loginExpired.update { it - id }
                        accountProfileCache = accountProfileCache - id
                        viewModelScope.launch { app.accountProfiles.remove(id) }
                    } else {
                        refreshAccountProfile(id, cookie)
                    }
                }
            }
        }
        viewModelScope.launch {
            // 正在放本地歌时改了“同名 .lrc 优先”或换了匹配：同一首歌重新取一次歌词，不用等下次播放
            val library = app.localLibrary
            var last: Pair<String, String>? = null
            combine(
                base.map { song -> song.current?.takeIf { it.source == LOCAL_SOURCE }?.id }.distinctUntilChanged(),
                library.index,
                library.prefs,
            ) { id, index, prefs ->
                id?.let { localId ->
                    val row = index.byId[localId]?.row
                    // 没有文件的设备上匹配是同步来的（或在这台设备上换的），也要跟着重取
                    val match = index.matchOf(localId)
                    localId to "${prefs.preferLrc}|${match?.source}:${match?.id}|${row?.lrcUri}"
                }
            }.distinctUntilChanged().collect { now ->
                val before = last
                last = now
                if (now == null || before == null || before.first != now.first || before.second == now.second) return@collect
                base.value.current?.takeIf { it.source == LOCAL_SOURCE && it.id == now.first }?.let { loadLyrics(it) }
            }
        }
        viewModelScope.launch {
            base.map { it.current?.cover.orEmpty() }.distinctUntilChanged().collectLatest { url ->
                if (url.isBlank()) return@collectLatest
                val seed = coverSeeds.seedFor(url) ?: return@collectLatest
                base.update { it.copy(coverSeed = seed, coverSeedUrl = url) }
                app.settings.lastSeed(seed)
                // 空闲时给队列里接下来几首预取色，切歌时直接命中缓存
                delay(1500)
                val queue = base.value.queue
                val index = queue.indexOfFirst { it.cover == url }
                queue.drop(index + 1).take(3).forEach { coverSeeds.seedFor(it.cover) }
            }
        }
        connectController()
        viewModelScope.launch {
            val loaded = runCatching { app.repository.providers() }.onSuccess { providers ->
                base.value = base.value.copy(providers = providers)
            }.isSuccess
            // 进程可能是桌面小组件或系统媒体控件拉起来的：界面真正打开了才读榜单、歌单，才做回前台同步
            uiLaunched.first { it }
            if (loaded) {
                val settings = app.settings.state.first()
                loadCharts(providerId = settings.chartsSource.ifBlank { null }, force = true)
                loadPlaylists(providerId = settings.playlistsSource.ifBlank { null }, force = true)
            }
            app.sync.syncIfStaleOnForeground()
        }
        viewModelScope.launch {
            // 每次打开 App 都检查更新；发现新版本弹一次更新弹窗等用户确认，不再自动下载
            uiLaunched.first { it }
            checkUpdatesInBackground()
        }
        // 更新包一进入 Ready 就打开系统安装器，不等人点按钮。同一个更新包只自动拉起一次：
        // install() 自己也会把阶段写成 Ready，重试时若再自动拉起，第二个会话会 abandon 掉第一个，
        // 系统就回一个“安装已取消”。界面不在前台时等回到 App 由 onAppForeground 处理。
        viewModelScope.launch {
            var autoInstalledFile: File? = null
            updateState.map { it.phase }.distinctUntilChanged().collect { phase ->
                // 重新下载（例如上次安装失败后重下）时清掉标记，新下好的包仍要自动拉起安装。
                if (phase == UpdatePhase.Downloading || phase == UpdatePhase.Verifying) autoInstalledFile = null
                val file = updateState.value.file
                if (phase == UpdatePhase.Ready && file != null && file != autoInstalledFile &&
                    ForegroundActivity.get() != null
                ) {
                    autoInstalledFile = file
                    launchUpdateInstaller()
                }
            }
        }
        // 当前形状由播放层抽：切歌、改形状设置时抽好，播放页和桌面小组件读同一个值
        viewModelScope.launch {
            combine(
                base.map { it.current?.key.orEmpty() }.distinctUntilChanged(),
                settingsState.map { it.coverShape }.distinctUntilChanged(),
            ) { key, choice -> key to choice }.collect { (key, choice) ->
                if (key.isNotBlank()) NowPlayingShape.resolve(choice, key)
            }
        }
        viewModelScope.launch {
            combine(base, anchor, connected) { ui, at, player -> widgetSnapshot(ui, at, player) }
                .distinctUntilChanged()
                .collect { WidgetHub.playback.value = it }
        }
        viewModelScope.launch {
            AudioFormatStatus.current.collect { format ->
                base.update { if (it.actualAudio == format) it else it.copy(actualAudio = format) }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            val cutoff = System.currentTimeMillis() - 90L * 24 * 60 * 60 * 1000
            runCatching { aggregateDao.pruneMatches(cutoff) }
            runCatching { aggregateDao.pruneTracks(cutoff) }
            val overrides = runCatching { aggregateDao.overrides() }.getOrDefault(emptyList())
            splitOverrideKeys = overrides
                .filter { it.action == "split" }
                .map { "${it.sourceKey}|${it.canonicalId}" }
                .toSet()
            mergeTargets = overrides
                .filter { it.action == "merge" }
                .mapNotNull { item ->
                    val target = item.canonicalId.removePrefix("src:")
                    if (target.isBlank()) null else item.sourceKey to target
                }
                .toMap()
        }
    }

    // ---------- charts ----------

    /** 按设置里的音乐源顺序排平台：默认来源、来源胶囊、换源面板都按这个先后。 */
    private fun List<ProviderInfo>.bySourceOrder(): List<ProviderInfo> {
        val order = settingsState.value.aggregation.priorityFor(map { it.id }).withIndex()
            .associate { (index, id) -> id to index }
        return sortedBy { order[it.id] ?: Int.MAX_VALUE }
    }

    fun selectChartSource(providerId: String) {
        if (_charts.value.providerId == providerId && _charts.value.loadedAt > 0) return
        viewModelScope.launch { app.settings.chartsSource(providerId) }
        loadCharts(providerId, force = false)
    }

    fun refreshCharts() {
        loadCharts(_charts.value.providerId.ifBlank { null }, force = true)
    }

    private fun loadCharts(providerId: String?, force: Boolean) {
        val providers = base.value.providers
        if (providers.isEmpty()) return
        val candidates = providers.filter { it.topLists || it.hotSongs }.bySourceOrder()
        val preferred = providerId ?: settingsState.value.chartsSource.takeIf { it.isNotBlank() }
        val target = preferred?.let { id -> candidates.find { it.id == id } ?: providers.find { it.id == id } }
            ?: candidates.find { it.id == settingsState.value.provider }
            ?: candidates.firstOrNull()
            ?: providers.first()
        val generation = ++chartsGeneration
        val cached = chartCache[target.id]
        if (!force && cached != null && System.currentTimeMillis() - cached.at < BROWSE_CACHE_MS) {
            _charts.value = ChartsUiState(
                providerId = target.id,
                providerName = target.name,
                supported = target.topLists,
                charts = cached.charts,
                featuredSongs = cached.featuredSongs,
                hotSongs = cached.hotSongs,
                loading = false,
                error = cached.error,
                loadedAt = cached.at,
            )
            return
        }
        _charts.value = ChartsUiState(
            providerId = target.id,
            providerName = target.name,
            supported = target.topLists,
            charts = if (force) emptyList() else _charts.value.charts.takeIf { _charts.value.providerId == target.id }.orEmpty(),
            featuredSongs = if (force) emptyList() else _charts.value.featuredSongs,
            hotSongs = if (force) emptyList() else _charts.value.hotSongs.takeIf { _charts.value.providerId == target.id }.orEmpty(),
            loading = target.topLists || target.hotSongs,
            error = "",
        )
        viewModelScope.launch {
            val cookie = cookieFor(target.id)
            val chartsResult = if (target.topLists) runCatching { app.repository.topLists(target.id, cookie) }
            else Result.success(emptyList())
            val hotResult = if (target.hotSongs) runCatching { app.repository.hotSongs(target.id, cookie, 12) }
            else Result.success(emptyList())
            val charts = chartsResult.getOrDefault(emptyList())
            val featured = charts.firstOrNull()
            val featuredSongs = if (featured != null && target.topListSongs) {
                runCatching { app.repository.topListSongs(target.id, cookie, featured.id).take(3) }
                    .getOrDefault(emptyList())
            } else {
                emptyList()
            }
            if (generation != chartsGeneration) return@launch
            val error = listOfNotNull(chartsResult.exceptionOrNull(), hotResult.exceptionOrNull())
                .firstOrNull()?.message.orEmpty()
            val hot = hotResult.getOrDefault(emptyList())
            chartCache[target.id] = CachedCharts(
                at = System.currentTimeMillis(),
                charts = charts,
                featuredSongs = featuredSongs,
                hotSongs = hot,
                error = error,
            )
            _charts.value = ChartsUiState(
                providerId = target.id,
                providerName = target.name,
                supported = target.topLists,
                charts = charts,
                featuredSongs = featuredSongs,
                hotSongs = hot,
                loading = false,
                error = error,
                loadedAt = System.currentTimeMillis(),
            )
        }
    }

    // ---------- playlists ----------

    fun selectPlaylistSource(providerId: String) {
        // 虚拟的「全部音源」只切筛选，绝不能拿它去请求某个平台
        if (providerId == ALL_PLAYLIST_SOURCES) {
            if (_playlists.value.allSources) return
            // 全音源只显示听歌模式；先记住单平台原来的页签，切回去时恢复。
            singleSourcePlaylistMode = _playlists.value.mode
            viewModelScope.launch { app.settings.playlistsSource(ALL_PLAYLIST_SOURCES) }
            loadAllSourcePlaylists(force = false)
            return
        }
        if (_playlists.value.providerId == providerId) return
        val leavingAllSources = _playlists.value.allSources
        viewModelScope.launch { app.settings.playlistsSource(providerId) }
        loadPlaylists(providerId, force = false, restoreMode = singleSourcePlaylistMode.takeIf { leavingAllSources })
    }

    fun refreshPlaylists() {
        val current = _playlists.value
        if (current.allSources) {
            loadAllSourcePlaylists(force = true)
            return
        }
        loadPlaylists(current.providerId.ifBlank { null }, force = true)
    }

    fun setPlaylistMode(mode: PlaylistMode) {
        val current = _playlists.value
        if (mode == PlaylistMode.Category && !current.canCategorize) return
        if (mode == PlaylistMode.Listening && !current.canListen) return
        _playlists.value = current.copy(mode = mode)
        // 记住上次选的浏览方式：下次打开歌单页还停在这儿，不用每次重新切
        viewModelScope.launch { app.settings.playlistsMode(mode.name) }
        if (current.allSources) {
            // 全音源：分类和听歌模式都按平台分别加载，不能落到任何单平台的请求上
            if (mode == PlaylistMode.Category &&
                current.aggregateCategories.isEmpty() &&
                !current.aggregateCategoriesLoading
            ) {
                loadCrossCategories()
            }
            if (mode == PlaylistMode.Listening &&
                current.listenSources.isEmpty() &&
                !current.listenSourcesLoading
            ) {
                loadAllListeningModes()
            }
            return
        }
        if (mode == PlaylistMode.Category && current.categoryPlaylists.isEmpty() && !current.categoryLoading) {
            loadCategory(current.selectedCategoryId, page = 1)
        }
        if (mode == PlaylistMode.Listening && current.listenModes.isEmpty() && !current.listenLoading) {
            loadListeningModes()
        }
    }

    fun selectListenGroup(group: String) {
        if (_playlists.value.listenGroup == group) return
        _playlists.update { it.copy(listenGroup = group) }
        viewModelScope.launch { app.settings.listenGroup(group) }
    }

    fun refreshListeningModes() {
        if (_playlists.value.allSources) {
            loadAllListeningModes()
            return
        }
        loadListeningModes()
    }

    private fun loadListeningModes() {
        val current = _playlists.value
        // 全音源的模式由 loadAllListeningModes 按平台分别加载，这里不能把虚拟 id 交给 Repository
        if (current.allSources) return
        val providerId = current.providerId.ifBlank { settingsState.value.provider }
        if (!current.canListen) return
        val generation = ++listenGeneration
        _playlists.update { it.copy(listenLoading = true, listenError = "") }
        viewModelScope.launch {
            val result = runCatching { app.repository.listeningModes(providerId, cookieFor(providerId)) }
            if (generation != listenGeneration) return@launch
            result.onSuccess { modes ->
                // 记住的分组在这个平台上可能不存在（换源、平台改了分组）：落回「全部」并一起记住。
                // 读最新状态而不是函数开头那份：拉列表时用户可能已经点了别的分组
                val remembered = _playlists.value.listenGroup
                val group = remembered
                    .takeIf { it == "全部" || modes.any { mode -> mode.group == it } } ?: "全部"
                if (group != remembered) app.settings.listenGroup(group)
                _playlists.update {
                    it.copy(
                        listenModes = modes,
                        listenLoading = false,
                        listenError = "",
                        listenGroup = group,
                    )
                }
            }.onFailure { error ->
                if (generation == listenGeneration) {
                    _playlists.update {
                        it.copy(
                            listenLoading = false,
                            listenError = error.message ?: "听歌模式加载失败",
                        )
                    }
                }
            }
        }
    }

    private fun updateAggregateListen(transform: (AggregateListenUi) -> AggregateListenUi) {
        _playlists.update { it.copy(aggregateListen = transform(it.aggregateListen)) }
    }

    /** 目录顺序：平台的模式按界面里的先后排，混排时轨道顺序据此决定。 */
    private fun aggregateDirectory(): Map<String, List<String>> =
        _playlists.value.listenSources.associate { it.providerId to it.modes.map { mode -> mode.id } }

    private fun aggregateLanes(selection: Map<String, List<String>>): List<AggregateLane> =
        AggregateFeedMixer.lanes(selection, aggregateDirectory())

    /** 旧版一个平台只存一个模式：读进来当作只勾了那一个。 */
    private fun parseAggregateSources(raw: String): Map<String, List<String>>? =
        runCatching { json.decodeFromString<Map<String, List<String>>>(raw) }.getOrNull()
            ?: runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrNull()
                ?.let(AggregateFeedMixer::fromSingleModes)

    private fun publishAggregateSelection() {
        val modes = _playlists.value.listenSources.associate { it.providerId to it.modes }
        val selected = aggregatePreference ?: AggregateFeedMixer.defaultSelection(modes)
        val weights = AggregateFeedMixer.cleanWeights(aggregateWeights, aggregateLanes(selected))
        updateAggregateListen { it.copy(selectedModes = selected, weights = weights) }
        // 恢复队列或设置晚于会话创建时，把最新权重补进已存在的会话。
        aggregateActiveFeed?.weights = weights
        restoreAggregateFeedIfNeeded()
    }

    /**
     * 进程重启后从恢复的队列重建聚合会话：复用原会话 id，播到队尾时才能继续续歌，
     * 旧尾部也不会被当成手动入队的歌。
     */
    private fun restoreAggregateFeedIfNeeded() {
        if (aggregateActiveFeed != null || aggregateStopped) return
        val queue = base.value.queue
        val feedId = AggregateFeedMixer.feedIdIn(queue) ?: return
        val selection = _playlists.value.aggregateListen.selectedModes
        if (selection.isEmpty()) return
        val feed = AggregateActiveFeed(
            selection,
            AggregateFeedMixer.cleanWeights(aggregateWeights, aggregateLanes(selection)),
            id = feedId,
        )
        // 当前曲之前的聚合曲目算已播，续取时不会把它们再当成未播尾部。
        val currentKey = base.value.current?.key
        val currentIndex = queue.indexOfFirst { it.key == currentKey }.takeIf { it >= 0 } ?: 0
        queue.take(currentIndex).forEach { song ->
            if (song.extra[AggregateFeedMetadata.SESSION] == feedId) {
                feed.playedTrackIds += "$AGGREGATE_QUEUE_ID_PREFIX${song.key}"
            }
        }
        aggregateActiveFeed = feed
        updateAggregateListen { it.copy(active = true) }
    }

    fun setAggregateListenSelection(selection: Map<String, List<String>>) {
        if (!_settingsReady.value) return
        // 换来源会重取批次，之前攒着的权重请求随即作废。
        aggregateWeightJob?.cancel()
        val clean = AggregateFeedMixer.cleanSelection(selection)
        if (clean == aggregatePreference) return
        val cleanWeights = AggregateFeedMixer.cleanWeights(aggregateWeights, aggregateLanes(clean))
        aggregatePreference = clean
        aggregateWeights = cleanWeights
        updateAggregateListen {
            it.copy(
                selectedModes = clean,
                weights = cleanWeights,
                sourceErrors = emptyMap(),
                message = "",
                retryable = false,
            )
        }
        viewModelScope.launch {
            try {
                app.settings.aggregateListenSources(json.encodeToString(clean))
                app.settings.aggregateListenWeights(json.encodeToString(cleanWeights))
            } catch (error: java.io.IOException) {
                message("推荐来源暂未保存，下次打开可能需要重选", error = true)
            }
        }
        val feed = aggregateActiveFeed
        when {
            clean.isEmpty() -> {
                stopAggregateListen()
                updateAggregateListen { it.copy(message = "已停用推荐，保留当前队列") }
            }
            feed != null -> {
                feed.weights = cleanWeights
                extendAggregateFeed(feed, clean, replace = clean != feed.selection)
            }
            _playlists.value.aggregateListen.starting -> {
                stopAggregateListen()
                startAggregateListen()
            }
        }
    }

    /** 播放中改权重也立即生效：只替换当前曲之后未播的聚合推荐。 */
    fun setAggregateListenWeight(providerId: String, modeId: String, weight: Int) {
        if (!_settingsReady.value) return
        val selection = _playlists.value.aggregateListen.selectedModes
        if (providerId !in selection) return
        val lane = AggregateLane(providerId, modeId)
        val cleanWeights = AggregateFeedMixer.cleanWeights(aggregateWeights + (lane.key to weight), aggregateLanes(selection))
        if (cleanWeights == aggregateWeights) return
        aggregateWeights = cleanWeights
        updateAggregateListen { it.copy(weights = cleanWeights) }
        viewModelScope.launch {
            try {
                app.settings.aggregateListenWeights(json.encodeToString(cleanWeights))
            } catch (error: java.io.IOException) {
                message("推荐权重暂未保存", error = true)
            }
        }
        val feed = aggregateActiveFeed ?: return
        // 连点档位只跑最后一轮：每次都会重取全部来源，立刻发请求既慢又浪费额度。
        aggregateWeightJob?.cancel()
        aggregateWeightJob = viewModelScope.launch {
            delay(AGGREGATE_WEIGHT_DEBOUNCE_MS)
            val active = aggregateActiveFeed ?: return@launch
            if (active !== feed) return@launch
            active.weights = cleanWeights
            extendAggregateFeed(active, selection, replace = true)
        }
    }

    /** 保持当前来源，重新取一批并替换尚未播放的推荐。 */
    fun refreshAggregateListen() {
        val feed = aggregateActiveFeed
        if (feed == null) {
            startAggregateListen()
            return
        }
        val selection = _playlists.value.aggregateListen.selectedModes
        if (selection.isEmpty()) return
        aggregateWeightJob?.cancel()
        extendAggregateFeed(feed, selection, replace = true)
    }

    fun startAggregateListen() {
        if (!_settingsReady.value || _playlists.value.aggregateListen.starting) return
        // 用户主动开播即视为重新启用；之后目录刷新不会再被停止标记挡住。
        aggregateStopped = false
        if (aggregateActiveFeed != null) {
            openPlayer(true)
            return
        }
        val selection = _playlists.value.aggregateListen.selectedModes
        if (selection.isEmpty()) {
            updateAggregateListen { it.copy(message = "请先启用一个推荐来源") }
            return
        }
        val lanes = aggregateLanes(selection)
        val weights = AggregateFeedMixer.cleanWeights(_playlists.value.aggregateListen.weights, lanes)
        directPlayJob?.cancel()
        _playlists.update { it.copy(listenStarting = "", quickListenStarting = false) }
        val generation = ++playbackStartGeneration
        val feed = AggregateActiveFeed(selection, weights)
        updateAggregateListen { it.copy(starting = true, sourceErrors = emptyMap(), message = "", retryable = false) }
        aggregateFeedJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val batches = mutableMapOf<String, AggregateSourceBatch>()
            var queueId: Int? = null
            var tried = 0
            fetchAggregateBatches(feed, lanes) { batch ->
                batches[batch.lane.key] = batch
                if (queueId == null && generation == playbackStartGeneration) {
                    // 首个可用来源先起播；各源都有独立尝试额度，不因先来的歌没版权而挡住其他平台。
                    for (song in AggregateFeedMixer.interleave(listOf(batch.songs)).take(3)) {
                        tried++
                        feed.attemptedStartKeys += song.key
                        val track = aggregateTrack(song)
                        val started = withTimeoutOrNull(4_000L) {
                            startTrack(track, listOf(track), null, openPlayer = true, generation = generation, aggregate = feed)
                        }
                        if (started == true || aggregateActiveFeed === feed) {
                            queueId = base.value.queueId
                            break
                        }
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            val startedQueue = queueId
            if (startedQueue == null && generation != playbackStartGeneration) return@launch
            if (startedQueue != null && (aggregateActiveFeed !== feed || base.value.queueId != startedQueue)) return@launch
            val errors = batches.values.filter { it.error.isNotBlank() }.associate { it.lane.key to it.error }
            if (startedQueue == null) {
                val notice = if (tried > 0) "暂时没有能播放的推荐歌曲" else "暂时没有来源能提供歌曲"
                updateAggregateListen { it.copy(starting = false, sourceErrors = errors, message = notice, retryable = true) }
                return@launch
            }
            val songs = lanes.map { batches[it.key]?.songs.orEmpty() }
            awaitAggregateQueueEdit()
            if (aggregateActiveFeed !== feed || base.value.queueId != startedQueue) return@launch
            val appended = applyAggregateBatch(feed, lanes, songs, replace = false)
            updateAggregateListen {
                it.copy(
                    appending = false,
                    sourceErrors = errors,
                    message = if (appended || songs.sumOf { batch -> batch.size } <= 1) "" else "暂未接入更多歌曲，可重试",
                    retryable = !appended,
                )
            }
            publishFeed()
        }.also { it.start() }
    }

    fun retryAggregateListen() {
        val feed = aggregateActiveFeed
        val selection = _playlists.value.aggregateListen.selectedModes
        if (feed == null) startAggregateListen()
        else if (selection.isNotEmpty()) extendAggregateFeed(feed, selection, replace = selection != feed.selection)
    }

    private fun stopAggregateListen() {
        if (aggregateActiveFeed == null && aggregateFeedJob == null) return
        aggregateStopped = true
        aggregateFeedJob?.cancel()
        aggregateFeedJob = null
        aggregateWeightJob?.cancel()
        aggregateActiveFeed = null
        updateAggregateListen {
            AggregateListenUi(
                selectedModes = it.selectedModes,
                weights = it.weights,
                settingsReady = it.settingsReady,
            )
        }
        publishFeed()
    }

    private suspend fun fetchAggregateBatches(
        feed: AggregateActiveFeed,
        lanes: List<AggregateLane>,
        onBatch: suspend (AggregateSourceBatch) -> Unit,
    ) {
        val directory = _playlists.value.listenSources.associateBy { it.providerId }
        aggregateSourceBatches(lanes) { lane ->
            val providerId = lane.providerId
            val modeId = lane.modeId
            val source = directory[providerId]
            val cookie = cookieFor(providerId)
            check(cookie.isNotBlank()) { "请先登录${providerName(providerId)}" }
            check(providerId !in _loginExpired.value) { "登录已过期，请重新登录" }
            val mode = source?.modes?.firstOrNull { it.id == modeId } ?: error(when {
                source?.loading == true -> "还在加载模式，请稍后重试"
                source?.error?.isNotBlank() == true -> source.error
                else -> "所选模式暂不可用，请重新选择或刷新"
            })
            val markers = mapOf(
                AggregateFeedMetadata.SESSION to feed.id,
                AggregateFeedMetadata.PROVIDER to providerId,
                AggregateFeedMetadata.MODE to mode.id,
                AggregateFeedMetadata.NAME to mode.name,
            )
            app.repository.listeningModeSongs(providerId, cookie, mode).map { song ->
                song.copy(extra = song.extra + markers)
            }
        }.collect { onBatch(it) }
    }

    private fun extendAggregateFeed(feed: AggregateActiveFeed, selection: Map<String, List<String>>, replace: Boolean) {
        aggregateFeedJob?.cancel()
        val queueId = base.value.queueId
        val lanes = aggregateLanes(selection)
        updateAggregateListen { it.copy(appending = true, message = "", retryable = false) }
        publishFeed()
        aggregateFeedJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val batches = mutableMapOf<String, AggregateSourceBatch>()
            fetchAggregateBatches(feed, lanes) { batches[it.lane.key] = it }
            awaitAggregateQueueEdit()
            if (aggregateActiveFeed !== feed || base.value.queueId != queueId) return@launch
            val appended = applyAggregateBatch(feed, lanes, lanes.map { batches[it.key]?.songs.orEmpty() }, replace)
            if (appended) {
                feed.selection = selection
                feed.weights = AggregateFeedMixer.cleanWeights(feed.weights, lanes)
            }
            updateAggregateListen { it.copy(
                appending = false,
                retryable = !appended,
                sourceErrors = batches.values.filter { batch -> batch.error.isNotBlank() }.associate { batch -> batch.lane.key to batch.error },
                message = when {
                    !appended && replace -> "新来源暂未接入，保留原队列"
                    !appended -> "暂时没有接上新歌，可重试"
                    replace -> "推荐来源已更新"
                    else -> ""
                },
            ) }
            publishFeed()
        }.also { it.start() }
    }

    private fun maybeExtendAggregateFeed(player: Player, index: Int) {
        val feed = aggregateActiveFeed ?: return
        val trackId = base.value.canonicalQueue.getOrNull(index)?.id ?: return
        if (index !in 0 until player.currentTimeline.windowCount || aggregateFeedJob?.isActive == true || feed.lastExtensionTrackId == trackId) return
        // 随机播放的剩余长度看真实播放顺序，而不是队列里的物理位置。
        var at = index
        repeat(FEED_EXTEND_THRESHOLD) {
            at = player.currentTimeline.getNextWindowIndex(at, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
            if (at == C.INDEX_UNSET) {
                feed.lastExtensionTrackId = trackId
                val selection = _playlists.value.aggregateListen.selectedModes
                if (selection.isNotEmpty()) extendAggregateFeed(feed, selection, replace = selection != feed.selection)
                return
            }
        }
    }

    private suspend fun awaitAggregateQueueEdit() {
        // 播放器正在两首之间混音时改时间线会取消淡化，等它自然接完再提交。
        CrossfadeStatus.transition.first { it == null }
        currentCoroutineContext().ensureActive()
    }

    private fun applyAggregateBatch(
        feed: AggregateActiveFeed,
        lanes: List<AggregateLane>,
        batches: List<List<Song>>,
        replace: Boolean,
    ): Boolean {
        val player = controller ?: return false
        val state = base.value
        val current = player.currentMediaItemIndex
        if (CrossfadeStatus.transition.value != null || !player.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS) || current !in state.queue.indices ||
            player.mediaItemCount != state.queue.size || state.canonicalQueue.size != state.queue.size ||
            state.queue.indices.any { player.getMediaItemAt(it).mediaId != state.queue[it].key }
        ) return false
        val playedKeys = state.queue.indices.filter {
            val id = state.canonicalQueue[it].id
            id in feed.playedTrackIds || id in feed.manualTrackIds
        }.mapTo(mutableSetOf()) { state.queue[it].key }
        val removals = AggregateFeedMixer.tailRemovalIndices(
            state.queue, current, replace,
            player.shuffleModeEnabled,
            playedKeys, feed.id,
        ).toSet()
        val kept = state.queue.indices.filterNot { it in removals }
        val known = kept.flatMap { listOf(state.queue[it]) + state.canonicalQueue[it].sources.map(TrackSource::song) }
        val fresh = AggregateFeedMixer.interleave(
            batches,
            known,
            weights = AggregateFeedMixer.weightList(lanes, feed.weights),
        ).filterNot { it.key in feed.attemptedStartKeys }
        if (fresh.isEmpty()) return false
        val tracks = fresh.map(::aggregateTrack)
        val queued = tracks.zip(fresh) { track, song -> AggregateFeedMetadata.preserve(song, preferredSong(track)) }
        val items = queued.map(::mediaItem)
        if (removals.isNotEmpty()) {
            // 旧的异步预解析不能写进换过的尾部；再用原下标倒序删，手动入队的歌原样保留。
            prefetchJob?.cancel()
            prefetchRevision.invalidate()
            prefetchIndex = -1
            removals.forEach { index ->
                val id = state.canonicalQueue[index].id
                resolvedSources.remove(id)
                prefetchedNotices.remove(id)
            }
        }
        player.addMediaItems(items)
        removals.sortedDescending().forEach { player.removeMediaItem(it) }
        base.update { it.copy(queue = kept.map(state.queue::get) + queued, canonicalQueue = kept.map(state.canonicalQueue::get) + tracks) }
        return true
    }

    private fun aggregateTrack(song: Song) = canonicalForSong(song).withAggregateQueueId(song)

    // 规范 id 可能相同（例如两段不同的现场录音）；漫游队列按推荐原曲保留独立身份。
    private fun CanonicalTrack.withAggregateQueueId(original: Song) = copy(id = "$AGGREGATE_QUEUE_ID_PREFIX${original.key}")

    /** 点一个听歌模式：取一批歌直接开播，队列末尾由播放器自动续取。 */

    fun playListeningMode(mode: ListeningMode) {
        // 模式自带真实来源；全音源只是筛选，起播仍落到具体平台
        val providerId = mode.source.takeIf { it.isNotBlank() && it != ALL_PLAYLIST_SOURCES }
            ?: _playlists.value.providerId.takeIf { it.isNotBlank() && it != ALL_PLAYLIST_SOURCES }
            ?: settingsState.value.provider
        // 会取消掉正在跑的「随便听听」，把它的转圈一起收掉
        _playlists.update { it.copy(listenStarting = mode.id, quickListenStarting = false) }
        directPlayJob?.cancel()
        directPlayJob = viewModelScope.launch {
            val cookie = cookieFor(providerId)
            val error = startListeningFeed(providerId, mode, cookie)
            _playlists.update { it.copy(listenStarting = "") }
            if (error != null) message(error, error = true)
        }
    }

    /** 推荐页的「随便听听」：不用先选模式，按顺序试到第一个真能出歌的。 */
    fun quickListen() {
        val current = _playlists.value
        if (!current.canListen) return
        // 全音源下推荐页不展示快捷入口；万一被组件等入口走到，也回退到具体平台，避免把 "all" 传给 Repository
        val providerId = current.providerId.takeIf { it.isNotBlank() && it != ALL_PLAYLIST_SOURCES }
            ?: settingsState.value.provider
        _playlists.update { it.copy(quickListenStarting = true) }
        directPlayJob?.cancel()
        directPlayJob = viewModelScope.launch {
            val cookie = cookieFor(providerId)
            val modes = current.listenModes.ifEmpty {
                val loaded = runCatching { app.repository.listeningModes(providerId, cookie) }.getOrElse {
                    if (it is CancellationException) throw it
                    _playlists.update { state -> state.copy(quickListenStarting = false) }
                    message(it.message ?: "听歌模式读取失败", error = true)
                    return@launch
                }
                _playlists.update {
                    it.copy(listenModes = loaded, listenLoading = false, listenError = "")
                }
                loaded
            }
            // 未登录时部分平台（猜你喜欢、私人漫游）会直接不出歌，往后试几个
            var lastError = "这个平台暂时没有听歌模式"
            for (mode in quickListenCandidates(modes).take(QUICK_LISTEN_TRIES)) {
                val error = startListeningFeed(providerId, mode, cookie)
                if (error == null) {
                    _playlists.update { it.copy(quickListenStarting = false) }
                    return@launch
                }
                lastError = error
            }
            _playlists.update { it.copy(quickListenStarting = false) }
            message(lastError, error = true)
        }
    }

    /**
     * 「随便听听」先试哪个模式：上次在播的那个 → 平台自己的主推荐（偏好模式、私人漫游这些非场景入口）
     * → 场景电台兜底。场景类入口未登录也出歌，但那是兜底，不该盖过平台给的主推荐。
     */
    private fun quickListenCandidates(modes: List<ListeningMode>): List<ListeningMode> {
        val ordered = mutableListOf<ListeningMode>()
        val seen = mutableSetOf<String>()
        fun offer(mode: ListeningMode) {
            if (seen.add(mode.id)) ordered += mode
        }
        _playlists.value.listenActive.takeIf { it.isNotBlank() }
            ?.let { active -> modes.find { it.id == active } }
            ?.let { offer(it) }
        modes.filterNot { it.group.contains("场景") }.forEach { offer(it) }
        modes.forEach { offer(it) }
        return ordered
    }

    /**
     * 起播一个听歌模式；失败返回可以直接展示的错误文案。[openPlayer] 为 false 时（桌面组件）不弹出播放页，
     * 并且等到装进播放器才返回。
     */
    private suspend fun startListeningFeed(
        providerId: String,
        mode: ListeningMode,
        cookie: String,
        openPlayer: Boolean = true,
    ): String? {
        val generation = beginPlaybackStart()
        val songs = runCatching { app.repository.listeningModeSongs(providerId, cookie, mode) }.getOrElse {
            if (it is CancellationException) throw it
            return it.message ?: "听歌模式读取失败"
        }
        currentCoroutineContext().ensureActive()
        if (generation != playbackStartGeneration) return null
        if (songs.isEmpty()) return "「${mode.name}」暂时没有歌曲"
        // 给队列里的歌打上模式标记：换队列后靠它判断还要不要继续续流。
        val marked = songs.map { it.copy(extra = it.extra + (FEED_MARK to mode.id)) }
        val feed = ActiveFeed(providerId, mode, cookie)
        val (selected, ordered) = newQueue(marked.first(), marked)
        if (!startTrack(selected, ordered, null, openPlayer, generation = generation, listening = feed)) {
            if (generation != playbackStartGeneration) return null
            return base.value.playbackNotice.ifBlank { "「${mode.name}」暂时放不了" }
        }
        message("已开启「${mode.name}」")
        return null
    }

    /** 把 activeFeed（含正在续取的状态）同步到 [MusicUiState.listeningFeed]；activeFeed 换了、appending 变了都要调。 */
    private fun publishFeed() {
        val aggregate = aggregateActiveFeed
        val feed = activeFeed
        val ui = if (aggregate != null) {
            ListeningFeedUi(
                modeId = aggregate.id,
                name = "聚合漫游",
                providerId = "",
                providerName = "",
                appending = _playlists.value.aggregateListen.appending,
                aggregate = true,
            )
        } else feed?.let {
            ListeningFeedUi(
                modeId = it.mode.id,
                name = it.mode.name,
                providerId = it.providerId,
                providerName = providerName(it.providerId),
                appending = it.appending,
            )
        }
        if (base.value.listeningFeed != ui) base.value = base.value.copy(listeningFeed = ui)
    }

    fun setCategoryGroup(group: String) {
        _playlists.update { it.copy(categoryGroup = group) }
    }

    fun selectCategory(category: PlaylistCategory) {
        _playlists.update {
            it.copy(
                selectedCategoryId = category.id,
                selectedCategoryName = category.name,
                categoryGroup = category.group.ifBlank { it.categoryGroup },
                categoryPlaylists = if (category.id == it.selectedCategoryId) it.categoryPlaylists else emptyList(),
            )
        }
        loadCategory(category.id, page = 1)
    }

    fun clearCategory() {
        _playlists.update {
            it.copy(
                selectedCategoryId = "",
                selectedCategoryName = "",
                categoryPlaylists = emptyList(),
                categoryPage = 1,
                categoryOpen = false,
                categoryError = "",
            )
        }
        loadCategory("", page = 1)
    }

    fun categoryPage(page: Int) {
        val current = _playlists.value
        if (page < 1 || page == current.categoryPage) return
        loadCategory(current.selectedCategoryId, page)
    }

    private fun loadPlaylists(providerId: String?, force: Boolean, restoreMode: PlaylistMode? = null) {
        // 冷启动时从设置恢复「全部音源」也会走到这里
        if (providerId == ALL_PLAYLIST_SOURCES) {
            loadAllSourcePlaylists(force)
            return
        }
        val providers = base.value.providers
        if (providers.isEmpty()) return
        val candidates = providers.filter { it.recommendedPlaylists || it.playlistCategories }.bySourceOrder()
        val preferred = providerId ?: settingsState.value.playlistsSource.takeIf { it.isNotBlank() }
        val target = preferred?.let { id -> candidates.find { it.id == id } ?: providers.find { it.id == id } }
            ?: candidates.find { it.id == settingsState.value.provider }
            ?: candidates.firstOrNull()
            ?: providers.first()
        val generation = ++playlistsGeneration
        val sameProvider = _playlists.value.providerId == target.id
        // 进程刚起来时 _playlists 还是初始状态：这时候用上次记住的浏览方式和分组，
        // 之后换源、刷新都沿用当前状态（换源时目标平台不支持才回退）
        val resumed = sameProvider || _playlists.value.providerId.isNotBlank()
        val mode = (restoreMode ?: if (resumed) _playlists.value.mode else settingsState.value.playlistsMode.toPlaylistMode())
            .takeIf { it != PlaylistMode.Category || target.playlistCategories }
            ?.takeIf { it != PlaylistMode.Listening || target.listeningModes }
            ?: PlaylistMode.Recommend
        _playlists.value = PlaylistsUiState(
            providerId = target.id,
            providerName = target.name,
            canRecommend = target.recommendedPlaylists,
            canCategorize = target.playlistCategories,
            canListen = target.listeningModes,
            // 换源后听歌模式要重新拉：不同平台的模式列表完全不是一回事
            listenModes = _playlists.value.listenModes.takeIf { sameProvider }.orEmpty(),
            listenGroup = if (resumed) {
                _playlists.value.listenGroup
            } else {
                settingsState.value.listenGroup.ifBlank { "全部" }
            },
            listenActive = _playlists.value.listenActive.takeIf { sameProvider }.orEmpty(),
            listenSources = _playlists.value.listenSources,
            aggregateListen = _playlists.value.aggregateListen,
            mode = mode,
            recommendationsLoading = target.recommendedPlaylists,
            categoriesLoading = target.playlistCategories,
        )
        if (_playlists.value.mode == PlaylistMode.Listening &&
            _playlists.value.listenModes.isEmpty() &&
            !_playlists.value.listenLoading
        ) {
            loadListeningModes()
        }
        viewModelScope.launch {
            val cookie = cookieFor(target.id)
            val recommendationCached = recommendationCache[target.id]
            val useRecommendationCache = !force && recommendationCached != null &&
                System.currentTimeMillis() - recommendationCached.at < BROWSE_CACHE_MS
            val recommendationsResult = if (target.recommendedPlaylists) {
                if (useRecommendationCache) Result.success(recommendationCached!!.items)
                else runCatching { app.repository.recommended(target.id, cookie) }
            } else {
                Result.success(emptyList())
            }
            if (generation != playlistsGeneration) return@launch
            if (target.recommendedPlaylists && !useRecommendationCache) {
                recommendationsResult.getOrNull()?.let {
                    recommendationCache[target.id] = CachedRecommendations(System.currentTimeMillis(), it)
                }
            }
            _playlists.update {
                it.copy(
                    recommendations = recommendationsResult.getOrDefault(emptyList()),
                    recommendationsLoading = false,
                    recommendationsError = recommendationsResult.exceptionOrNull()?.message.orEmpty(),
                )
            }
            val categoriesResult = if (target.playlistCategories) {
                runCatching { app.repository.categories(target.id, cookie) }
            } else {
                Result.success(emptyList())
            }
            if (generation != playlistsGeneration) return@launch
            _playlists.update {
                it.copy(
                    categories = categoriesResult.getOrDefault(emptyList()),
                    categoriesLoading = false,
                    categoriesError = categoriesResult.exceptionOrNull()?.message.orEmpty(),
                )
            }
            if (_playlists.value.mode == PlaylistMode.Category &&
                _playlists.value.categoryPlaylists.isEmpty() &&
                target.playlistCategories
            ) {
                loadCategory(_playlists.value.selectedCategoryId, page = 1)
            }
        }
    }

    // ---------- 全音源歌单 ----------

    /**
     * 切到「全部音源」或刷新：按能力挑出可分类 / 可听歌模式的平台，
     * 再把虚拟筛选和真实平台拆开——虚拟 id 不会出现在任何 Repository 调用里。
     */
    private fun loadAllSourcePlaylists(force: Boolean) {
        val providers = base.value.providers
        if (providers.isEmpty()) return
        val categoryProviders = providers.filter { it.playlistCategories }.bySourceOrder()
        val listenProviders = providers.filter { it.listeningModes }.bySourceOrder()
        val generation = ++playlistsGeneration
        val current = _playlists.value
        // 全音源筛选只保留听歌模式（推荐/分类页签隐藏）；没有可听平台时才回退推荐兜底。
        val mode = if (listenProviders.isNotEmpty()) PlaylistMode.Listening else PlaylistMode.Recommend
        val loadListeningNow = listenProviders.isNotEmpty() &&
            (force || (current.listenSources.isEmpty() && mode == PlaylistMode.Listening))
        val hasCategories = categoryProviders.isNotEmpty()
        _playlists.value = PlaylistsUiState(
            providerId = ALL_PLAYLIST_SOURCES,
            providerName = "全部音源",
            allSources = true,
            canRecommend = true,
            canCategorize = hasCategories,
            canListen = listenProviders.isNotEmpty(),
            mode = mode,
            aggregateGroup = current.aggregateGroup,
            // 没有平台支持分类时，之前选中的聚合分类不能继续挂在界面上
            aggregateSelectedKey = current.aggregateSelectedKey.takeIf { hasCategories }.orEmpty(),
            aggregateCategory = current.aggregateCategory.takeIf { hasCategories },
            aggregateCategoriesLoading = hasCategories,
            aggregateSourceErrors = emptyMap(),
            listenSources = current.listenSources,
            aggregateListen = current.aggregateListen,
            listenSourcesLoading = loadListeningNow,
            listenActive = current.listenActive,
            listenStarting = current.listenStarting,
        )
        viewModelScope.launch {
            if (categoryProviders.isNotEmpty()) loadCrossCategories(categoryProviders, force, generation)
            // 听歌模式等切到这个页签时再拉；刷新时一起更新
            if (loadListeningNow) loadAllListeningModes()
        }
    }

    /** 只重拉分类列表（从推荐切到分类时用），不打扰已经加载好的听歌模式。 */
    private fun loadCrossCategories() {
        val providers = base.value.providers.filter { it.playlistCategories }.bySourceOrder()
        if (providers.isEmpty()) return
        val generation = ++playlistsGeneration
        viewModelScope.launch { loadCrossCategories(providers, force = false, generation) }
    }

    /**
     * 各平台分类各自请求：失败只记在来源级错误里，成功来源照常汇总展示。
     * [force] 为 true 时重算当前选中聚合分类的第一页。
     */
    private suspend fun loadCrossCategories(
        providers: List<ProviderInfo>,
        force: Boolean,
        generation: Int,
    ) {
        val results = providers.map { provider ->
            provider to runCatching { app.repository.categories(provider.id, cookieFor(provider.id)) }
        }
        if (generation != playlistsGeneration || !_playlists.value.allSources) return
        val ok = linkedMapOf<String, ProviderCategories>()
        val errors = linkedMapOf<String, String>()
        results.forEach { (provider, result) ->
            result.onSuccess { categories ->
                ok[provider.id] = ProviderCategories(provider.id, provider.name, categories)
            }.onFailure { error ->
                errors[provider.id] = error.message ?: "分类加载失败"
            }
        }
        crossCategorySources.clear()
        crossCategorySources.putAll(ok)
        val aggregated = aggregateCategories(ok.values.toList())
        val groups = aggregateCategoryGroups(aggregated)
        _playlists.update { state ->
            if (!state.allSources) state
            else state.copy(
                aggregateCategories = aggregated,
                aggregateCategoriesLoading = false,
                // 之前记下的分组在新分类里不存在时回到「全部」，避免分类 chip 区空白
                aggregateGroup = state.aggregateGroup.takeIf { it in groups } ?: "全部",
                // 整体错误只在所有来源都失败时给；部分失败由来源级错误块逐项展示
                aggregateCategoriesError = if (aggregated.isEmpty() && errors.isNotEmpty()) "分类列表没有加载出来" else "",
                aggregateSourceErrors = errors,
            )
        }
        val selected = _playlists.value.aggregateCategory
        if (selected != null) {
            val fresh = aggregated.find { it.key == selected.category.key }
            if (fresh == null) {
                _playlists.update { it.copy(aggregateCategory = null, aggregateSelectedKey = "") }
            } else if (force) {
                // 刷新时保留当前分类，但按最新分支重新从第一页取数
                openAggregateCategory(fresh, force = true)
            }
        }
    }

    /** 单独重试一个平台的分类列表；其他平台已经成功的分类继续保留。 */
    fun retryAggregateCategoriesSource(providerId: String) {
        if (!_playlists.value.allSources) return
        val provider = base.value.providers.find { it.id == providerId } ?: return
        _playlists.update { state ->
            if (!state.allSources) state
            else state.copy(
                aggregateCategoriesLoading = true,
                aggregateSourceErrors = state.aggregateSourceErrors - providerId,
            )
        }
        viewModelScope.launch {
            val result = runCatching { app.repository.categories(providerId, cookieFor(providerId)) }
            if (!_playlists.value.allSources) return@launch
            result.onSuccess { categories ->
                crossCategorySources[providerId] = ProviderCategories(providerId, provider.name, categories)
                val aggregated = aggregateCategories(crossCategorySources.values.toList())
                val groups = aggregateCategoryGroups(aggregated)
                _playlists.update { state ->
                    if (!state.allSources) state
                    else state.copy(
                        aggregateCategories = aggregated,
                        aggregateCategoriesLoading = false,
                        aggregateGroup = state.aggregateGroup.takeIf { it in groups } ?: "全部",
                        aggregateSourceErrors = state.aggregateSourceErrors - providerId,
                    )
                }
            }.onFailure { error ->
                _playlists.update { state ->
                    if (!state.allSources) state
                    else state.copy(
                        aggregateCategoriesLoading = false,
                        aggregateSourceErrors = state.aggregateSourceErrors +
                            (providerId to (error.message ?: "分类加载失败")),
                    )
                }
            }
        }
    }

    fun setAggregateGroup(group: String) {
        _playlists.update { it.copy(aggregateGroup = group) }
    }

    fun selectAggregateCategory(category: AggregateCategory) {
        openAggregateCategory(category, force = false)
    }

    /** 回到聚合分类总览；在途的来源请求靠代次丢弃。 */
    fun clearAggregateCategory() {
        ++aggregateCategoryGeneration
        _playlists.update { it.copy(aggregateSelectedKey = "", aggregateCategory = null) }
    }

    /** 选中一个聚合分类：按它的每个平台分支分别重新加载第一页。 */
    private fun openAggregateCategory(category: AggregateCategory, force: Boolean) {
        val current = _playlists.value
        if (!current.allSources) return
        if (!force && current.aggregateCategory?.category?.key == category.key) return
        // 新选分类作废上一个分类的在途请求；之后同一分类的翻页/重试共享这个代次
        ++aggregateCategoryGeneration
        val ui = AggregateCategoryUi(
            category = category,
            sources = category.branches.map { AggregateCategorySourceUi(branch = it) },
        )
        _playlists.update {
            it.copy(
                aggregateSelectedKey = category.key,
                aggregateGroup = category.group,
                aggregateCategory = ui,
            )
        }
        loadAggregateCategorySources(
            categoryKey = category.key,
            targets = category.branches.associate { it.providerId to 1 },
            force = force,
        )
    }

    /** 只给一个来源翻下一页；点某个平台分组下的「加载更多」时不影响其他平台。 */
    fun loadMoreAggregateSource(providerId: String) {
        val ui = _playlists.value.aggregateCategory ?: return
        val source = ui.sources.find { it.branch.providerId == providerId } ?: return
        if (!source.hasMore || source.loading || source.error.isNotBlank()) return
        loadAggregateCategorySources(
            categoryKey = ui.category.key,
            targets = mapOf(providerId to source.page + 1),
            force = false,
        )
    }

    /** 重试聚合分类里失败的一个来源：按它自己的页码重试，其他来源不动。 */
    fun retryAggregateCategorySource(providerId: String) {
        val ui = _playlists.value.aggregateCategory ?: return
        val source = ui.sources.find { it.branch.providerId == providerId } ?: return
        loadAggregateCategorySources(
            categoryKey = ui.category.key,
            targets = mapOf(providerId to source.page.coerceAtLeast(1)),
            force = true,
        )
    }

    /**
     * 每个来源单独请求各自的原生分类页。页码、缓存 key 和重试都带 providerId + categoryId，
     * 这样分页和刷新不会把 A 平台的第 N 页接到 B 平台后面。
     */
    private fun loadAggregateCategorySources(
        categoryKey: String,
        targets: Map<String, Int>,
        force: Boolean,
    ) {
        if (targets.isEmpty()) return
        val generation = aggregateCategoryGeneration
        _playlists.update { state ->
            if (!state.allSources || state.aggregateSelectedKey != categoryKey) return@update state
            val ui = state.aggregateCategory ?: return@update state
            state.copy(
                aggregateCategory = ui.copy(
                    sources = ui.sources.map { source ->
                        if (source.branch.providerId in targets) source.copy(loading = true, error = "")
                        else source
                    },
                ),
            )
        }
        viewModelScope.launch {
            targets.forEach { (providerId, page) ->
                launch {
                    val branch = _playlists.value.aggregateCategory
                        ?.sources?.find { it.branch.providerId == providerId }?.branch ?: return@launch
                    val cacheKey = "$providerId|${branch.categoryId}|$page"
                    val cached = categoryCache[cacheKey]
                        ?.takeIf { !force && System.currentTimeMillis() - it.at < BROWSE_CACHE_MS }
                    val result = if (cached != null) {
                        Result.success(cached.items)
                    } else {
                        runCatching {
                            // 只带真实 providerId 和原生 categoryId；「全部音源」不会走到这里
                            app.repository.categoryPlaylists(
                                providerId,
                                cookieFor(providerId),
                                branch.categoryId,
                                page,
                                AGGREGATE_CATEGORY_PAGE_SIZE,
                            )
                        }
                    }
                    if (generation != aggregateCategoryGeneration) return@launch
                    if (cached == null) {
                        result.getOrNull()?.let {
                            categoryCache[cacheKey] = CachedCategory(System.currentTimeMillis(), it)
                        }
                    }
                    result.onSuccess { items ->
                        // 平台没填 source 时用所属来源兜底；只补平台自己的身份，不改平台与歌单 id
                        val safeItems = items.map { item ->
                            if (item.source.isBlank()) item.copy(source = providerId) else item
                        }
                        _playlists.update { state ->
                            if (!state.allSources || state.aggregateSelectedKey != categoryKey) return@update state
                            val ui = state.aggregateCategory ?: return@update state
                            state.copy(
                                aggregateCategory = ui.copy(
                                    sources = ui.sources.map { source ->
                                        if (source.branch.providerId != providerId) source
                                        else source.copy(
                                            playlists = (if (page <= 1) safeItems else source.playlists + safeItems)
                                                .distinctBy { "${it.source}:${it.id}" },
                                            page = page,
                                            loading = false,
                                            error = "",
                                            hasMore = safeItems.size >= AGGREGATE_CATEGORY_PAGE_SIZE,
                                        )
                                    },
                                ),
                            )
                        }
                    }.onFailure { error ->
                        _playlists.update { state ->
                            if (!state.allSources || state.aggregateSelectedKey != categoryKey) return@update state
                            val ui = state.aggregateCategory ?: return@update state
                            state.copy(
                                aggregateCategory = ui.copy(
                                    sources = ui.sources.map { source ->
                                        if (source.branch.providerId != providerId) source
                                        else source.copy(loading = false, error = error.message ?: "分类加载失败")
                                    },
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    // ---------- 全音源听歌模式 ----------

    /** 各平台真实模式按平台展示；同名模式不合并，启动时仍用模式自己的 source。 */
    private fun loadAllListeningModes() {
        val providers = base.value.providers.filter { it.listeningModes }.bySourceOrder()
        if (!_playlists.value.allSources) return
        if (providers.isEmpty()) {
            _playlists.update { it.copy(listenSources = emptyList(), listenSourcesLoading = false) }
            return
        }
        val generation = ++crossListenGeneration
        val existing = _playlists.value.listenSources.associateBy { it.providerId }
        _playlists.update { state ->
            if (!state.allSources) state
            else state.copy(
                // 刷新时保留旧模式先显示，加载中的平台单独转圈
                listenSources = providers.map { provider ->
                    val old = existing[provider.id]
                    ListenSourceUi(
                        providerId = provider.id,
                        providerName = provider.name,
                        modes = old?.modes.orEmpty(),
                        loading = true,
                    )
                },
                listenSourcesLoading = true,
            )
        }
        viewModelScope.launch {
            providers.forEach { provider ->
                launch {
                    val result = runCatching { app.repository.listeningModes(provider.id, cookieFor(provider.id)) }
                    if (generation != crossListenGeneration) return@launch
                    _playlists.update { state ->
                        if (!state.allSources) return@update state
                        val next = state.listenSources.map { source ->
                            if (source.providerId != provider.id) source
                            else result.fold(
                                onSuccess = { modes ->
                                    source.copy(
                                        modes = listeningModesForSource(provider.id, provider.name, modes).modes,
                                        loading = false,
                                        error = "",
                                    )
                                },
                                onFailure = { error ->
                                    source.copy(loading = false, error = error.message ?: "听歌模式加载失败")
                                },
                            )
                        }
                        state.copy(listenSources = next, listenSourcesLoading = next.any { it.loading })
                    }
                    publishAggregateSelection()
                }
            }
        }
    }

    /** 单独重试一个平台的听歌模式；其他平台的成功结果不受影响。 */
    fun retryListenSource(providerId: String) {
        if (!_playlists.value.allSources) return
        val provider = base.value.providers.find { it.id == providerId } ?: return
        _playlists.update { state ->
            if (!state.allSources) state
            else state.copy(
                listenSources = state.listenSources.map {
                    if (it.providerId == providerId) it.copy(loading = true, error = "") else it
                },
                listenSourcesLoading = true,
            )
        }
        viewModelScope.launch {
            val result = runCatching { app.repository.listeningModes(providerId, cookieFor(providerId)) }
            _playlists.update { state ->
                if (!state.allSources) return@update state
                val next = state.listenSources.map { source ->
                    if (source.providerId != providerId) source
                    else result.fold(
                        onSuccess = { modes ->
                            source.copy(
                                modes = listeningModesForSource(providerId, provider.name, modes).modes,
                                loading = false,
                                error = "",
                            )
                        },
                        onFailure = { error ->
                            source.copy(loading = false, error = error.message ?: "听歌模式加载失败")
                        },
                    )
                }
                state.copy(listenSources = next, listenSourcesLoading = next.any { it.loading })
            }
            publishAggregateSelection()
        }
    }

    private fun loadCategory(categoryId: String, page: Int) {
        val current = _playlists.value
        // 全音源没有单平台 categoryId；分类页走聚合分类，各自按真实来源取数
        if (current.allSources || current.providerId == ALL_PLAYLIST_SOURCES) return
        val providerId = current.providerId.ifBlank { settingsState.value.provider }
        val safePage = page.coerceAtLeast(1)
        val generation = ++categoryGeneration
        val key = "$providerId|$categoryId|$safePage"
        _playlists.update {
            it.copy(
                categoryOpen = true,
                selectedCategoryId = categoryId,
                categoryPage = safePage,
                categoryLoading = true,
                categoryError = "",
            )
        }
        viewModelScope.launch {
            val cached = categoryCache[key]
            val result = if (cached != null && System.currentTimeMillis() - cached.at < BROWSE_CACHE_MS) {
                Result.success(cached.items)
            } else {
                runCatching {
                    app.repository.categoryPlaylists(providerId, cookieFor(providerId), categoryId, safePage, 30)
                }
            }
            if (generation != categoryGeneration) return@launch
            if (result.isSuccess && categoryCache[key] == null) {
                categoryCache[key] = CachedCategory(System.currentTimeMillis(), result.getOrDefault(emptyList()))
            }
            result.onFailure { error ->
                if (generation == categoryGeneration) {
                    _playlists.update {
                        it.copy(
                            categoryLoading = false,
                            categoryError = error.message ?: "分类加载失败",
                        )
                    }
                }
            }.onSuccess { items ->
                _playlists.update {
                    it.copy(
                        categoryPlaylists = items,
                        categoryLoading = false,
                        categoryError = "",
                    )
                }
            }
        }
    }

    // ---------- collection detail ----------

    /**
     * 详情页按返回栈分开存（key 见 [collectionKey]）：歌手 → 专辑 → 另一个歌手 → 专辑这样一路点下去，
     * 返回时每一层还是自己的内容。[_collection] 是当前在前台的那一页，播放全部 / 收藏 / 加入队列都对它操作；
     * 页面回到前台时由路由调 [activateCollection] 切回来。
     */
    private val _collectionPages = MutableStateFlow<Map<String, CollectionUiState>>(emptyMap())
    val collectionPages: StateFlow<Map<String, CollectionUiState>> = _collectionPages
    private val collectionJobs = HashMap<String, Job>()

    /** 新开一页详情：放进缓存、设为当前页、通知界面跳转。 */
    private fun showCollection(state: CollectionUiState) {
        _collectionPages.update { pages ->
            val next = LinkedHashMap(pages)
            next.remove(state.key)
            next[state.key] = state
            while (next.size > MAX_COLLECTION_PAGES) next.remove(next.keys.first())
            next
        }
        _collection.value = state
        _events.tryEmit(UiEvent.OpenCollection(state.title, state.key))
    }

    /** 改某一页；它正好在前台时同步到 [_collection]。页面已被挤出缓存就丢掉这次结果。 */
    private fun updateCollection(key: String, transform: (CollectionUiState) -> CollectionUiState) {
        var updated: CollectionUiState? = null
        _collectionPages.update { pages ->
            val current = pages[key] ?: return@update pages
            val next = transform(current)
            updated = next
            pages + (key to next)
        }
        val next = updated ?: return
        if (_collection.value.key == key) _collection.value = next
    }

    /**
     * 详情页回到前台（进入、或从上一层返回）：把它设为当前页。进程被回收后从返回栈恢复时缓存是空的，
     * 按 key 里的类型、平台和 id 重新加载（标题等加载回来再补）。
     */
    fun activateCollection(key: String) {
        val cached = _collectionPages.value[key]
        if (cached != null) {
            if (_collection.value.key != key) _collection.value = cached
            return
        }
        val parsed = parseCollectionKey(key)
        if (parsed == null) {
            // 按名字找的专辑（`Album|平台|name:专辑名`）：没有平台 id，按名字重新找一次
            val parts = key.split('|', limit = 3)
            if (parts.size != 3 || parts[0] != CollectionKind.Album.name || !parts[2].startsWith("name:")) return
            val state = CollectionUiState(
                key = key,
                kind = CollectionKind.Album,
                title = parts[2].removePrefix("name:"),
                source = parts[1],
                sourceName = providerName(parts[1]),
                loading = true,
            )
            _collectionPages.update { it + (key to state) }
            _collection.value = state
            resolveAlbumByName(key)
            return
        }
        val (kind, source, id) = parsed
        val state = CollectionUiState(
            key = key,
            kind = kind,
            id = id,
            // 进程被回收后只剩 key：相似歌曲的种子歌名已经丢了，先给通用标题，曲目照常按 id 重新请求
            title = if (kind == CollectionKind.Similar) "相似歌曲" else "",
            source = source,
            sourceName = providerName(source),
            loading = true,
        )
        _collectionPages.update { it + (key to state) }
        _collection.value = state
        loadCollection(key)
    }

    fun openChart(chart: TopList) {
        val source = chart.source.ifBlank { _charts.value.providerId.ifBlank { settingsState.value.provider } }
        val subtitle = listOf(
            chart.updateFrequency.ifBlank { chart.description },
            "${chart.trackCount} 首".takeIf { chart.trackCount > 0 },
        ).filterNotNull().filter { it.isNotBlank() }.joinToString(" / ")
        val key = collectionKey(CollectionKind.Chart, source, chart.id)
        showCollection(
            CollectionUiState(
                key = key,
                kind = CollectionKind.Chart,
                id = chart.id,
                title = chart.name,
                subtitle = subtitle,
                cover = chart.cover,
                source = source,
                sourceName = providerName(source),
                loading = true,
            ),
        )
        loadCollection(key)
    }

    fun openPlaylist(playlist: Playlist, album: Boolean) {
        openCollection(playlist, if (album) CollectionKind.Album else CollectionKind.Playlist)
    }

    /** 歌手页的专辑卡片、专辑页底部的“更多专辑”。没有 id（从歌曲归并出来的）就按名字在平台上找。 */
    fun openAlbum(album: AlbumSummary) {
        if (album.id.isNotBlank()) {
            openCollection(album.toPlaylist(), CollectionKind.Album)
        } else {
            openAlbumByName(album.name, album.artist, album.source, album.cover)
        }
    }

    /** 搜索结果里的歌手：打开歌手页（资料 + 热门歌曲 + 专辑 + 简介）。 */
    fun openArtist(playlist: Playlist) {
        val key = artistPages.open(playlist, settingsState.value.provider)
        _events.tryEmit(UiEvent.OpenArtist(key))
    }

    /**
     * 歌曲上的歌手名 → 歌手页：在歌曲所在平台按名字找这个歌手，平台查不了歌手就用浏览来源 / 第一个能查的平台。
     * 从播放页、海报墙进来时先把它们收起来，露出导航里的歌手页。
     */
    fun openArtistByName(name: String, song: Song? = null) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val key = artistPages.openByName(trimmed, song?.source.orEmpty())
        base.value = base.value.copy(playerOpen = false, posterOpen = false)
        _events.tryEmit(UiEvent.OpenArtist(key))
    }

    /** 歌曲 → 它所在的专辑。歌曲带了专辑 id 且平台能读专辑就直接开；否则按专辑名 + 歌手在平台上找。 */
    fun openAlbumOf(song: Song) {
        if (song.album.isBlank()) return
        base.value = base.value.copy(playerOpen = false, posterOpen = false)
        val id = albumIdOf(song)
        val provider = base.value.providers.find { it.id == song.source }
        if (id.isNotBlank() && provider?.albumSongs == true) {
            openCollection(
                Playlist(id = id, name = song.album, cover = song.cover, creator = song.artist, source = song.source),
                CollectionKind.Album,
            )
        } else {
            openAlbumByName(song.album, song.artist, song.source, song.cover)
        }
    }

    /**
     * 相似歌曲做成一张只读的临时歌单：和歌单详情共用同一个页面与队列逻辑，浏览本身不写任何歌单。
     * key 里只存种子歌的平台 id；进程回收后按它重建种子再请求，所以标题里的种子歌名只在本次会话可见。
     */
    fun openSimilarSongs(song: Song) {
        val target = similarTarget(song) ?: return
        if (!app.repository.supportsSimilarSongs(target.source) || target.id.isBlank()) return
        base.value = base.value.copy(playerOpen = false, posterOpen = false)
        val key = collectionKey(CollectionKind.Similar, target.source, target.id)
        showCollection(
            CollectionUiState(
                key = key,
                kind = CollectionKind.Similar,
                id = target.id,
                title = "相似歌曲 · ${target.title}",
                subtitle = target.artist,
                cover = target.cover,
                source = target.source,
                sourceName = providerName(target.source),
                loading = true,
            ),
        )
        loadCollection(key)
    }

    /** 按专辑名 + 歌手搜专辑：页面先开出来（名字、封面），找到后再读曲目。 */
    private fun openAlbumByName(name: String, artist: String, preferSource: String, cover: String) {
        val candidates = albumSearchProviders()
        val source = candidates.firstOrNull { it.id == preferSource }?.id ?: candidates.firstOrNull()?.id
        if (source == null) {
            message("没有可以查专辑的平台", error = true)
            return
        }
        val key = collectionKey(CollectionKind.Album, source, "name:$name")
        showCollection(
            CollectionUiState(
                key = key,
                kind = CollectionKind.Album,
                id = "",
                title = name,
                subtitle = artist,
                cover = cover,
                source = source,
                sourceName = providerName(source),
                loading = true,
            ),
        )
        resolveAlbumByName(key)
    }

    /** 按页面里记的专辑名（title）、歌手（subtitle）在它的平台上搜这张专辑，找到后补上 id 再读曲目。 */
    private fun resolveAlbumByName(key: String) {
        val page = _collectionPages.value[key] ?: return
        val name = page.title
        val artist = page.subtitle
        val source = page.source
        val cover = page.cover
        updateCollection(key) { it.copy(loading = true, error = "") }
        collectionJobs[key]?.cancel()
        collectionJobs[key] = viewModelScope.launch {
            val keyword = listOf(name, splitArtistNames(artist).firstOrNull().orEmpty()).filter { it.isNotBlank() }.joinToString(" ")
            val found = runCatching { app.repository.searchAlbums(source, cookieFor(source), keyword) }
                .getOrElse {
                    if (it is CancellationException) throw it
                    emptyList()
                }
                .let { pickAlbum(name, artist, it) }
            if (found == null) {
                updateCollection(key) {
                    it.copy(loading = false, error = "没有在${providerName(source)}找到专辑“$name”")
                }
                return@launch
            }
            updateCollection(key) {
                it.copy(
                    id = found.id,
                    title = found.name.ifBlank { name },
                    cover = found.cover.ifBlank { cover },
                    subtitle = found.creator.ifBlank { artist },
                    album = found.toAlbumSummary().takeIf { album -> album.hasHeaderInfo() },
                )
            }
            loadCollection(key)
        }
    }

    private fun openCollection(playlist: Playlist, kind: CollectionKind) {
        val source = playlist.source.ifBlank { settingsState.value.provider }
        // 歌手名就是标题，副标题不再重复“歌手”
        val fallback = when (kind) {
            CollectionKind.Album -> "专辑"
            CollectionKind.Artist -> ""
            else -> "歌单"
        }
        val subtitle = listOf(
            playlist.creator.ifBlank { fallback },
            "${playlist.trackCount} 首".takeIf { playlist.trackCount > 0 } ?: "",
        ).filter { it.isNotBlank() }.joinToString(" / ")
        val key = collectionKey(kind, source, playlist.id)
        // 搜索结果 / 歌手专辑列表里已经带了发行时间、厂牌等，专辑详情回来之前头部先用它们
        val seedAlbum = if (kind == CollectionKind.Album) playlist.toAlbumSummary().takeIf { it.hasHeaderInfo() } else null
        showCollection(
            CollectionUiState(
                key = key,
                kind = kind,
                id = playlist.id,
                title = playlist.name,
                subtitle = subtitle,
                cover = playlist.cover,
                source = source,
                sourceName = providerName(source),
                loading = true,
                album = seedAlbum,
            ),
        )
        loadCollection(key)
    }

    /** 按页面里记的类型读曲目；专辑另外读头部资料和同一歌手的其他专辑。 */
    private fun loadCollection(key: String) {
        val current = _collectionPages.value[key] ?: return
        if (current.id.isBlank()) return
        collectionJobs[key]?.cancel()
        updateCollection(key) { it.copy(loading = true, error = "") }
        val source = current.source
        val cookie = cookieFor(source)
        collectionJobs[key] = viewModelScope.launch {
            if (current.kind == CollectionKind.Album) {
                val result = runCatching { app.repository.albumDetail(source, cookie, current.id) }
                result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                val detail = result.getOrNull()
                updateCollection(key) { state ->
                    val album = detail?.album?.let { mergeAlbumHeader(state.album, it) } ?: state.album
                    state.copy(
                        songs = detail?.songs.orEmpty(),
                        loading = false,
                        error = result.exceptionOrNull()?.message.orEmpty(),
                        title = state.title.ifBlank { album?.name.orEmpty() },
                        cover = state.cover.ifBlank { album?.cover.orEmpty() },
                        album = album,
                    )
                }
                if (detail != null) loadMoreAlbums(key)
                return@launch
            }
            if (current.kind == CollectionKind.Similar) {
                // 网易的 id 是数字 song_id，QQ 的 id 是 MID，两边都只需平台 id；QQ 会在 similarSongs 里自己补数字 id
                val seed = Song(id = current.id, source = source)
                val result = runCatching { app.repository.similarSongs(source, cookie, seed) }
                result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                updateCollection(key) {
                    it.copy(
                        songs = result.getOrDefault(emptyList()),
                        loading = false,
                        error = result.exceptionOrNull()?.message.orEmpty(),
                    )
                }
                return@launch
            }
            val result = runCatching {
                when (current.kind) {
                    CollectionKind.Chart -> app.repository.topListSongs(source, cookie, current.id)
                    CollectionKind.Artist -> app.repository.artistSongs(source, cookie, current.id)
                    else -> app.repository.playlistSongs(source, cookie, current.id)
                }
            }
            result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            updateCollection(key) {
                it.copy(
                    songs = result.getOrDefault(emptyList()),
                    loading = false,
                    error = result.exceptionOrNull()?.message.orEmpty(),
                )
            }
        }
    }

    /** 专辑页底部“更多专辑”：主歌手的其他专辑。没有歌手 id 时按歌手名在同一平台上找一次。 */
    private suspend fun loadMoreAlbums(key: String) {
        val state = _collectionPages.value[key] ?: return
        val source = state.source
        val cookie = cookieFor(source)
        val artistName = splitArtistNames(
            state.album?.artist.orEmpty().ifBlank { state.songs.firstOrNull()?.artist.orEmpty() },
        ).firstOrNull().orEmpty()
        val provider = base.value.providers.find { it.id == source }
        val artistId = state.album?.artistId?.takeIf { it.isNotBlank() }
            ?: if (artistName.isNotBlank() && provider?.searchArtist == true) {
                runCatching { pickArtist(artistName, app.repository.searchArtists(source, cookie, artistName)) }
                    .getOrElse {
                        if (it is CancellationException) throw it
                        null
                    }
                    ?.id
            } else {
                null
            }
        if (artistId.isNullOrBlank()) return
        val page = runCatching { app.repository.artistAlbums(source, cookie, artistId, 1, 20) }.getOrElse {
            if (it is CancellationException) throw it
            return
        }
        val titleKey = TrackNormalizer.keyOf(state.title)
        val others = page.albums.filter { it.id != state.id && TrackNormalizer.keyOf(it.name) != titleKey }
        updateCollection(key) {
            it.copy(
                moreAlbums = others,
                album = (it.album ?: AlbumSummary(id = it.id, name = it.title, source = source, artist = artistName))
                    .copy(artistId = artistId),
            )
        }
    }

    /** 能按名字搜专辑并读专辑曲目的平台，浏览来源在前。 */
    private fun albumSearchProviders(): List<ProviderInfo> {
        val browse = settingsState.value.provider
        return enabledProviders().filter { it.searchAlbum && it.albumSongs }.sortedByDescending { it.id == browse }
    }

    /** 能按名字搜歌手的平台，浏览来源在前；歌手页从歌曲进来时按这个顺序挑平台。 */
    private fun artistSearchProviders(): List<ProviderInfo> {
        val browse = settingsState.value.provider
        return enabledProviders().filter { it.searchArtist }.sortedByDescending { it.id == browse }
    }

    fun retryCollection() {
        val current = _collection.value
        if (current.key.isBlank()) return
        if (current.id.isBlank() && current.kind == CollectionKind.Album) {
            resolveAlbumByName(current.key)
            return
        }
        loadCollection(current.key)
    }

    // ---------- artist page ----------

    private val artistPages by lazy {
        ArtistPages(
            scope = viewModelScope,
            repository = app.repository,
            cookieFor = ::cookieFor,
            providerName = ::providerName,
            artistProviders = ::artistSearchProviders,
        )
    }
    val artistPagesState: StateFlow<Map<String, ArtistUiState>> get() = artistPages.pages

    fun ensureArtist(key: String) = artistPages.ensure(key)
    fun retryArtist(key: String) = artistPages.retry(key)
    fun loadMoreArtistAlbums(key: String) = artistPages.loadMoreAlbums(key)

    /** 歌手页的“播放热门 / 随机播放”。 */
    fun playArtist(key: String, shuffle: Boolean = false) {
        val songs = artistPages.pages.value[key]?.visibleSongs.orEmpty()
        if (songs.isEmpty()) {
            message("歌手的歌还没有加载完成")
            return
        }
        val queue = if (shuffle) songs.shuffled() else songs
        play(queue.first(), queue)
    }

    /** 歌手页的歌接到播放队列末尾。 */
    fun queueArtist(key: String) {
        val songs = artistPages.pages.value[key]?.visibleSongs.orEmpty()
        if (songs.isEmpty()) {
            message("歌手的歌还没有加载完成")
            return
        }
        enqueueSongs(songs)
    }

    /** 把歌手的热门歌曲存成一张本地歌单（以歌手名命名）。 */
    fun saveArtistSongs(key: String) {
        val state = artistPages.pages.value[key] ?: return
        val songs = state.visibleSongs
        if (songs.isEmpty()) {
            message("歌手的歌还没有加载完成")
            return
        }
        addSongsToLibrary(state.displayName, songs)
    }
    fun playCollection(openPlayer: Boolean = true) {
        val songs = _collection.value.songs
        if (songs.isNotEmpty()) play(songs.first(), songs, openPlayer)
    }

    fun saveCollectionToLibrary() {
        val collection = _collection.value
        if (collection.songs.isEmpty()) {
            message("当前歌单还没有加载完成")
            return
        }
        if (collection.kind == CollectionKind.Playlist && collection.id.isNotBlank()) {
            bindPlatformPlaylist(
                name = collection.title,
                provider = collection.source,
                remoteId = collection.id,
                cover = collection.cover,
                songs = collection.songs,
            )
        } else {
            addSongsToLibrary(collection.title, collection.songs)
        }
    }

    fun closeCollection() {
        _collection.value = CollectionUiState()
    }

    // ---------- discover: 追加分页、直接播放榜单 / 歌单、加入队列、封面取色 ----------

    private val _categoryEndKey = MutableStateFlow("")

    /** 当前分类已经没有下一页。键里带上列表长度，重新进入同一分类时自动失效。 */
    val categoryEnd: StateFlow<Boolean> = combine(_playlists, _categoryEndKey) { playlists, key ->
        key.isNotEmpty() && key == categoryEndKey(playlists, playlists.categoryPlaylists.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private fun categoryEndKey(playlists: PlaylistsUiState, size: Int) =
        "${playlists.providerId}|${playlists.selectedCategoryId}|$size"

    /** 手机和平板滚到底时把下一页接在后面；电视仍用 categoryPage() 整页翻。失败时页码不前进，再调一次就是重试。 */
    fun loadMoreCategory() {
        val current = _playlists.value
        if (current.allSources) return
        if (current.categoryLoading) return
        if (current.categoryPlaylists.isEmpty()) {
            loadCategory(current.selectedCategoryId, page = 1)
            return
        }
        if (_categoryEndKey.value == categoryEndKey(current, current.categoryPlaylists.size)) return
        val providerId = current.providerId.ifBlank { settingsState.value.provider }
        val categoryId = current.selectedCategoryId
        val page = current.categoryPage + 1
        val generation = ++categoryGeneration
        _playlists.update { it.copy(categoryLoading = true, categoryError = "") }
        viewModelScope.launch {
            val key = "$providerId|$categoryId|$page"
            val cached = categoryCache[key]
            val result = if (cached != null && System.currentTimeMillis() - cached.at < BROWSE_CACHE_MS) {
                Result.success(cached.items)
            } else {
                runCatching { app.repository.categoryPlaylists(providerId, cookieFor(providerId), categoryId, page, 30) }
            }
            if (generation != categoryGeneration) return@launch
            val latest = _playlists.value
            // 换平台、刷新会整体替换状态而不经过 categoryGeneration，旧分类的下一页不能接到新列表后面
            if (latest.categoryPlaylists !== current.categoryPlaylists || latest.selectedCategoryId != categoryId) {
                _playlists.update { it.copy(categoryLoading = false) }
                return@launch
            }
            result.onFailure { error ->
                _playlists.value = latest.copy(categoryLoading = false, categoryError = error.message ?: "分类加载失败")
            }.onSuccess { items ->
                categoryCache[key] = CachedCategory(System.currentTimeMillis(), items)
                val merged = (latest.categoryPlaylists + items).distinctBy { "${it.source}:${it.id}" }
                if (merged.size == latest.categoryPlaylists.size) {
                    _categoryEndKey.value = categoryEndKey(latest, merged.size)
                }
                _playlists.value = latest.copy(
                    categoryPlaylists = merged,
                    categoryPage = if (merged.size > latest.categoryPlaylists.size) page else latest.categoryPage,
                    categoryLoading = false,
                    categoryError = "",
                )
            }
        }
    }

    /** 重新读取当前页（电视翻页失败后的重试；categoryPage() 遇到同一页会直接返回）。 */
    fun retryCategory() {
        val current = _playlists.value
        if (current.allSources) return
        loadCategory(current.selectedCategoryId, current.categoryPage)
    }

    /** 直接播放的读取任务：连点时只保留最后一次，免得先点的晚返回反而把后点的顶掉。 */
    private var directPlayJob: Job? = null

    /** 不进详情页直接播放整个榜单（轮播、电视 Hero 上的播放键）。 */
    fun playChart(chart: TopList) {
        val source = chart.source.ifBlank { _charts.value.providerId.ifBlank { settingsState.value.provider } }
        directPlayJob?.cancel()
        directPlayJob = viewModelScope.launch {
            val songs = runCatching { app.repository.topListSongs(source, cookieFor(source), chart.id) }
                .getOrElse {
                    if (it is CancellationException) throw it
                    message(it.message ?: "榜单读取失败", error = true)
                    return@launch
                }
            if (songs.isEmpty()) {
                message("这个榜单暂时没有歌曲", error = true)
            } else {
                play(songs.first(), songs, origin = PlaybackOrigin("collection", collectionKey(CollectionKind.Chart, source, chart.id), chart.name))
            }
        }
    }

    /** 不进详情页直接播放歌单或专辑。 */
    fun playPlaylist(playlist: Playlist, album: Boolean = false) {
        val source = playlist.source.ifBlank { settingsState.value.provider }
        directPlayJob?.cancel()
        directPlayJob = viewModelScope.launch {
            val songs = runCatching {
                if (album) app.repository.albumSongs(source, cookieFor(source), playlist.id)
                else app.repository.playlistSongs(source, cookieFor(source), playlist.id)
            }.getOrElse {
                if (it is CancellationException) throw it
                message(it.message ?: "歌单读取失败", error = true)
                return@launch
            }
            if (songs.isEmpty()) {
                message("这个歌单暂时没有歌曲", error = true)
            } else {
                val kind = if (album) CollectionKind.Album else CollectionKind.Playlist
                play(songs.first(), songs, origin = PlaybackOrigin("collection", collectionKey(kind, source, playlist.id), playlist.name))
            }
        }
    }

    /** 把详情页的歌接到播放队列末尾；队列为空时直接播放。已在队列里的不重复添加。 */
    fun enqueueCollection() {
        val songs = _collection.value.songs
        if (songs.isEmpty()) {
            message("当前歌单还没有加载完成")
            return
        }
        enqueueSongs(songs)
    }

    /** 一批歌接到播放队列末尾；队列为空时直接播放。已在队列里的不重复添加。 */
    private fun enqueueSongs(songs: List<Song>) {
        val player = controller
        if (player == null || base.value.queue.isEmpty()) {
            play(songs.first(), songs)
            return
        }
        materializeDormant(player)
        val known = base.value.canonicalQueue.map { it.id }.toSet()
        val alreadyQueued = base.value.queue.mapTo(mutableSetOf()) { it.key }
        base.value.canonicalQueue.forEach { track -> track.sources.forEach { alreadyQueued += it.song.key } }
        val tracks = songs.filterNot { it.key in alreadyQueued }.map(::canonicalForSong).distinctBy { it.id }.filter { it.id !in known }
        if (tracks.isEmpty()) {
            message("这些歌已经在播放队列里")
            return
        }
        val queued = tracks.map { preferredSong(it) }
        player.addMediaItems(queued.map(::mediaItem))
        base.value = base.value.copy(
            queue = base.value.queue + queued,
            canonicalQueue = base.value.canonicalQueue + tracks,
        )
        message("已加入播放队列：${tracks.size} 首")
    }

    /** 封面种子色（详情页头部渐变、电视 Hero 换色），与播放页共用缓存。 */
    suspend fun coverSeed(url: String): Int? = coverSeeds.seedFor(url)

    // ---------- search ----------

    fun setSearchQuery(value: String) {
        _search.update { it.copy(query = value, suggestions = emptyList()) }
        requestSearchSuggestions(value)
    }

    /** 搜索首页空一栏的热门搜索词；成功拿到的结果在本进程内按 TTL 复用。 */
    fun loadHotSearchKeywords() {
        val now = System.currentTimeMillis()
        if (_search.value.hotKeywords.isNotEmpty() && now - hotKeywordsLoadedAt < HOT_KEYWORDS_TTL_MS) return
        if (hotSearchJob?.isActive == true) return
        hotSearchJob = viewModelScope.launch {
            val words = fetchHotSearchKeywords()
            if (words.isNotEmpty()) {
                hotKeywordsLoadedAt = System.currentTimeMillis()
                _search.update { it.copy(hotKeywords = words) }
            }
        }
    }

    private fun requestSearchSuggestions(value: String) {
        searchSuggestJob?.cancel()
        val keyword = value.trim()
        if (keyword.isEmpty() || isLinkQuery(keyword)) return
        searchSuggestJob = viewModelScope.launch {
            delay(SEARCH_SUGGEST_DEBOUNCE_MS)
            val suggestions = fetchSearchSuggestions(keyword)
            if (_search.value.query.trim() == keyword) {
                _search.update { it.copy(suggestions = suggestions) }
            }
        }
    }

    private suspend fun fetchSearchSuggestions(keyword: String): List<String> = coroutineScope {
        val providers = enabledProviders().mapNotNull { info ->
            NativeProviders.get(info.id)?.takeIf { it.supportsSearchSuggestions }
        }
        if (providers.isEmpty()) return@coroutineScope emptyList()
        val batches = providers.map { provider ->
            async {
                try {
                    withTimeoutOrNull(SEARCH_SUGGEST_TIMEOUT_MS) {
                        provider.searchSuggestions(cookieFor(provider.info.id), keyword)
                    }.orEmpty()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Throwable) {
                    emptyList()
                }
            }
        }.map { it.await() }
        batches.flatten()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_SEARCH_SUGGESTIONS)
    }

    private suspend fun fetchHotSearchKeywords(): List<String> {
        val enabled = enabledProviders().mapNotNull { info ->
            NativeProviders.get(info.id)?.takeIf { it.supportsHotSearchKeywords }
        }
        // 默认启用平台里只有汽水提供热搜词；用户把汽水关掉时仍用它匿名取一份候选词
        val providers = enabled.ifEmpty {
            listOfNotNull(
                NativeProviders.get(SodaProvider.SODA_PROVIDER_ID)?.takeIf { it.supportsHotSearchKeywords },
            )
        }
        for (provider in providers) {
            val words = try {
                withTimeoutOrNull(SEARCH_SUGGEST_TIMEOUT_MS) {
                    provider.hotSearchKeywords(cookieFor(provider.info.id))
                }.orEmpty()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                emptyList()
            }
            if (words.isNotEmpty()) {
                return words.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_HOT_KEYWORDS)
            }
        }
        return emptyList()
    }

    fun submitSearch(value: String = _search.value.query) {
        val text = value.trim()
        if (text.isBlank()) return
        searchSuggestJob?.cancel()
        _search.update {
            it.copy(
                query = text,
                submittedQuery = text,
                submission = it.submission + 1,
                page = 1,
                aggregateGroups = emptyList(),
                aggregateCollections = emptyList(),
                providerStates = emptyMap(),
                collectionProviderStates = emptyMap(),
                aggregateStatus = SearchStatus.Idle,
                collectionStatus = SearchStatus.Idle,
                error = "",
                hasMore = false,
                myPlaylistHits = emptyList(),
                suggestions = emptyList(),
            )
        }
        viewModelScope.launch { app.settings.addSearchHistory(text) }
        if (isLinkQuery(text)) {
            openLink(text)
            return
        }
        search(page = 1, force = true)
    }

    fun setSearchKind(kind: SearchKind) {
        if (kind == SearchKind.Link) return
        _search.update { it.copy(kind = kind, page = 1) }
        if (_search.value.submittedQuery.isNotBlank() && !isLinkQuery(_search.value.submittedQuery)) {
            search(page = 1, force = true)
        }
    }

    fun clearSearch() {
        aggregateSearchJob?.cancel()
        collectionSearchJob?.cancel()
        playlistSearchJob?.cancel()
        searchSuggestJob?.cancel()
        _search.update { SearchUiState(submission = it.submission, hotKeywords = it.hotKeywords) }
    }

    fun removeSearchHistory(query: String) {
        viewModelScope.launch { app.settings.removeSearchHistory(query) }
    }

    fun clearSearchHistory() {
        viewModelScope.launch { app.settings.clearSearchHistory() }
    }

    fun searchMore() {
        val current = _search.value
        if (current.submittedQuery.isBlank() || !current.hasMore || current.loading) return
        search(page = current.page + 1, force = true)
    }

    fun isLinkQuery(query: String): Boolean = LINK_PATTERN.containsMatchIn(query.trim())

    /** 撤销清除 / 删除搜索记录：按原顺序写回；撤销前新搜的词排在最前。 */
    fun restoreSearchHistory(items: List<String>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val added = settingsState.value.searchHistory.filterNot { it in items }
            val merged = (added + items).distinct().take(20)
            app.settings.clearSearchHistory()
            merged.asReversed().forEach { app.settings.addSearchHistory(it) }
        }
    }

    /**
     * 只重试本次失败、超时或被跳过的平台。已返回的平台结果保留，
     * 分组和排序按全部启用平台重新计算（引擎只拿到失败平台时算不出正确的覆盖率和平台名）。
     */
    fun retryFailedSearch() {
        val current = _search.value
        val query = current.submittedQuery.trim()
        if (query.isBlank() || current.loading) return
        if (current.kind != SearchKind.Song) {
            search(page = 1, force = true)
            return
        }
        val failedIds = current.providerStates.values.filter {
            it.status == ProviderStatus.Timeout || it.status == ProviderStatus.Error || it.status == ProviderStatus.Skipped
        }.map { it.providerId }.toSet()
        val all = enabledProviders()
        val retry = all.filter { it.id in failedIds }
        if (retry.isEmpty()) {
            search(page = 1, force = true)
            return
        }
        aggregateSearchJob?.cancel()
        val generation = ++aggregateSearchGeneration
        _search.update { state ->
            state.copy(
                loading = true,
                error = "",
                aggregateStatus = SearchStatus.Partial,
                providerStates = state.providerStates +
                    retry.associate { it.id to ProviderSearchState(it.id, it.name, ProviderStatus.Loading) },
            )
        }
        aggregateSearchJob = viewModelScope.launch {
            val names = all.associate { it.id to it.name }
            val priority = settingsState.value.aggregation.priorityFor(all.map { it.id })
            val preferred = priority.firstOrNull() ?: all.first().id
            fun regroup(): List<CanonicalTrack> {
                val cookies = settingsState.value.cookies
                val groups = TrackMatcher.group(
                    aggregateSongs, names, cookies, settingsState.value.aggregation.threshold(), priority,
                    splitOverrideKeys, mergeTargets,
                )
                return TrackMatcher.rank(groups, all.size, priority, preferred, cookies)
            }
            try {
                searchEngine.search(query, retry, force = true, page = 1).collect { update ->
                    if (generation != aggregateSearchGeneration || update !is SearchUpdate.ProviderArrived) return@collect
                    val status = when {
                        update.timedOut -> ProviderStatus.Timeout
                        update.error != null -> ProviderStatus.Error
                        else -> ProviderStatus.Success
                    }
                    val merged = (aggregateSongs[update.providerId].orEmpty() + update.songs).distinctBy { it.key }
                    aggregateSongs = aggregateSongs + (update.providerId to merged)
                    val providerState = ProviderSearchState(
                        providerId = update.providerId,
                        providerName = update.providerName,
                        status = status,
                        count = merged.size,
                        elapsedMs = update.elapsedMs,
                        error = update.error.orEmpty(),
                    )
                    val groups = regroup()
                    _search.update {
                        it.copy(providerStates = it.providerStates + (update.providerId to providerState), aggregateGroups = groups)
                    }
                }
                if (generation == aggregateSearchGeneration) {
                    val groups = regroup()
                    _search.update {
                        val allFailed = it.providerStates.values.isNotEmpty() && it.providerStates.values.all { state ->
                            state.status == ProviderStatus.Timeout || state.status == ProviderStatus.Error || state.status == ProviderStatus.Skipped
                        }
                        it.copy(
                            aggregateGroups = groups,
                            aggregateStatus = when {
                                groups.isNotEmpty() -> SearchStatus.Complete
                                allFailed -> SearchStatus.Failed
                                else -> SearchStatus.Empty
                            },
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation == aggregateSearchGeneration) {
                    _search.update { it.copy(error = error.message ?: "重试失败") }
                }
            } finally {
                if (generation == aggregateSearchGeneration) {
                    _search.update { it.copy(loading = false) }
                }
            }
        }
    }

    private fun search(page: Int, force: Boolean) {
        val current = _search.value
        val query = current.submittedQuery.trim()
        if (query.isBlank()) return
        when (current.kind) {
            SearchKind.Song -> searchAggregated(query, force, page)
            SearchKind.Album, SearchKind.Playlist, SearchKind.Artist -> searchCollections(current.kind, query)
            SearchKind.MyPlaylists -> searchMyPlaylists(query)
            SearchKind.Link -> openLink(query)
        }
    }

    /**
     * 全歌单找歌：本地自建歌单、绑定的平台歌单（内容已缓存在本机）和我的收藏的并集，纯本地、不联网。
     * 歌单多的时候（几百个、上万首）读库和反序列化都在 IO 上做，期间界面显示加载。
     */
    private fun searchMyPlaylists(query: String) {
        playlistSearchJob?.cancel()
        val generation = ++playlistSearchGeneration
        _search.update {
            it.copy(loading = true, error = "", myPlaylistHits = emptyList(), page = 1)
        }
        playlistSearchJob = viewModelScope.launch {
            val hits = try {
                withContext(Dispatchers.IO) {
                    // 一次把全部条目读出来按歌单分组：几百个歌单逐个查会把一次本地搜索拆成几百次查询
                    val entriesByList = libraryDao.allEntriesOnce().groupBy { it.playlistId }
                    val playlists = libraryDao.playlistsOnce()
                        .filter { it.deletedAt == null }
                        .sortedBy { it.createdAt }
                        .map { playlist ->
                            OwnPlaylist(
                                id = playlist.id,
                                name = playlist.name,
                                songs = entriesByList[playlist.id].orEmpty()
                                    .sortedBy { it.position }
                                    .mapNotNull { entry ->
                                        runCatching { json.decodeFromString<Song>(entry.payload) }.getOrNull()
                                    },
                            )
                        }
                    val favorites = app.database.dao().songsOnce(PlaylistTransfer.FAVORITE_BUCKET)
                        .mapNotNull { saved ->
                            runCatching { json.decodeFromString<Song>(saved.payload) }.getOrNull()
                        }
                    searchOwnPlaylists(playlists, favorites, query)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLog.w("Search", "全歌单找歌失败：${error.message}")
                if (generation == playlistSearchGeneration) {
                    _search.update { it.copy(loading = false, error = "读取本机歌单失败：${error.message.orEmpty()}") }
                }
                return@launch
            }
            if (generation != playlistSearchGeneration) return@launch
            _search.update { it.copy(loading = false, myPlaylistHits = hits) }
        }
    }

    private fun searchAggregated(query: String, force: Boolean, page: Int) {
        aggregateSearchJob?.cancel()
        val generation = ++aggregateSearchGeneration
        if (page == 1) {
            aggregateSongs = emptyMap()
            _search.update {
                it.copy(
                    loading = true,
                    error = "",
                    aggregateStatus = SearchStatus.Loading,
                    aggregateGroups = emptyList(),
                    providerStates = emptyMap(),
                    hasMore = false,
                    page = 1,
                )
            }
        } else {
            _search.update { it.copy(loading = true, error = "", page = page) }
        }
        aggregateSearchJob = viewModelScope.launch {
            val providers = enabledProviders()
            if (providers.isEmpty()) {
                _search.update {
                    it.copy(loading = false, error = "没有启用可搜索的平台", aggregateStatus = SearchStatus.Failed)
                }
                return@launch
            }
            try {
                searchEngine.search(query, providers, force, page, aggregateSongs).collect { update ->
                    if (generation != aggregateSearchGeneration) return@collect
                    when (update) {
                        is SearchUpdate.ProviderArrived -> {
                            val status = when {
                                update.timedOut -> ProviderStatus.Timeout
                                update.error != null -> ProviderStatus.Error
                                else -> ProviderStatus.Success
                            }
                            val merged = (aggregateSongs[update.providerId].orEmpty() + update.songs).distinctBy { it.key }
                            aggregateSongs = aggregateSongs + (update.providerId to merged)
                            val providerState = ProviderSearchState(
                                providerId = update.providerId,
                                providerName = update.providerName,
                                status = status,
                                count = merged.size,
                                elapsedMs = update.elapsedMs,
                                error = update.error.orEmpty(),
                            )
                            _search.update {
                                it.copy(
                                    providerStates = it.providerStates + (update.providerId to providerState),
                                    aggregateStatus = SearchStatus.Partial,
                                )
                            }
                        }
                        is SearchUpdate.Groups -> _search.update { it.copy(aggregateGroups = update.groups) }
                        is SearchUpdate.FromCache -> {
                            aggregateSongs = update.songs
                            _search.update {
                                it.copy(
                                    aggregateGroups = update.groups,
                                    providerStates = update.states,
                                    aggregateStatus = SearchStatus.Complete,
                                    hasMore = update.hasMore,
                                )
                            }
                        }
                        is SearchUpdate.Completed -> {
                            val states = _search.value.providerStates.values
                            val allFailed = states.isNotEmpty() && states.all {
                                it.status == ProviderStatus.Timeout ||
                                    it.status == ProviderStatus.Error ||
                                    it.status == ProviderStatus.Skipped
                            }
                            _search.update {
                                it.copy(
                                    aggregateGroups = update.groups,
                                    aggregateStatus = when {
                                        update.groups.isNotEmpty() -> SearchStatus.Complete
                                        allFailed -> SearchStatus.Failed
                                        else -> SearchStatus.Empty
                                    },
                                    hasMore = update.hasMore,
                                    loading = false,
                                )
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation == aggregateSearchGeneration) {
                    _search.update {
                        it.copy(
                            loading = false,
                            error = error.message ?: "聚合搜索失败",
                            aggregateStatus = SearchStatus.Failed,
                        )
                    }
                }
            } finally {
                if (generation == aggregateSearchGeneration) {
                    _search.update { it.copy(loading = false) }
                }
            }
        }
    }

    private fun searchCollections(kind: SearchKind, query: String) {
        collectionSearchJob?.cancel()
        val generation = ++collectionSearchGeneration
        _search.update {
            it.copy(
                loading = true,
                error = "",
                aggregateCollections = emptyList(),
                collectionProviderStates = emptyMap(),
                collectionStatus = SearchStatus.Loading,
                page = 1,
            )
        }
        collectionSearchJob = viewModelScope.launch {
            val providers = enabledProviders().filter {
                when (kind) {
                    SearchKind.Album -> it.searchAlbum
                    SearchKind.Artist -> it.searchArtist
                    else -> it.searchPlaylist
                }
            }
            if (providers.isEmpty()) {
                _search.update {
                    it.copy(loading = false, error = "没有启用支持${kind.label}搜索的平台", collectionStatus = SearchStatus.Failed)
                }
                return@launch
            }
            val names = providers.associate { it.id to it.name }
            val priority = settingsState.value.aggregation.priorityFor(providers.map { it.id })
            val results = ConcurrentHashMap<String, List<Playlist>>()
            val states = ConcurrentHashMap<String, ProviderSearchState>()
            val semaphore = Semaphore(3)
            try {
                supervisorScope {
                    providers.forEach { provider ->
                        launch(Dispatchers.IO) {
                            val started = System.currentTimeMillis()
                            val outcome = semaphore.withPermit {
                                try {
                                    Result.success(
                                        withTimeoutOrNull(6_000) {
                                            when (kind) {
                                                SearchKind.Album ->
                                                    app.repository.searchAlbums(provider.id, cookieFor(provider.id), query)
                                                SearchKind.Artist ->
                                                    app.repository.searchArtists(provider.id, cookieFor(provider.id), query)
                                                else ->
                                                    app.repository.searchPlaylists(provider.id, cookieFor(provider.id), query)
                                            }
                                        }
                                    )
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    Result.failure(error)
                                }
                            }
                            val elapsed = System.currentTimeMillis() - started
                            val lists = outcome.getOrNull().orEmpty()
                            val timedOut = outcome.isSuccess && outcome.getOrNull() == null
                            val error = outcome.exceptionOrNull()?.message ?: if (timedOut) "请求超时" else ""
                            val status = when {
                                timedOut -> ProviderStatus.Timeout
                                error.isNotBlank() -> ProviderStatus.Error
                                else -> ProviderStatus.Success
                            }
                            val providerState = ProviderSearchState(provider.id, provider.name, status, lists.size, elapsed, error)
                            states[provider.id] = providerState
                            results[provider.id] = lists
                            if (generation == collectionSearchGeneration) {
                                _search.update {
                                    it.copy(
                                        aggregateCollections = CollectionMatcher.group(results, names, kind, priority),
                                        collectionProviderStates = it.collectionProviderStates + (provider.id to providerState),
                                        collectionStatus = SearchStatus.Partial,
                                    )
                                }
                            }
                        }
                    }
                }
                if (generation == collectionSearchGeneration) {
                    val grouped = CollectionMatcher.group(results, names, kind, priority)
                    val allFailed = states.isNotEmpty() && states.values.all {
                        it.status == ProviderStatus.Timeout ||
                            it.status == ProviderStatus.Error ||
                            it.status == ProviderStatus.Skipped
                    }
                    _search.update {
                        it.copy(
                            aggregateCollections = grouped,
                            collectionStatus = when {
                                grouped.isNotEmpty() -> SearchStatus.Complete
                                allFailed -> SearchStatus.Failed
                                else -> SearchStatus.Empty
                            },
                            loading = false,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation == collectionSearchGeneration) {
                    _search.update {
                        it.copy(
                            loading = false,
                            error = error.message ?: "聚合搜索失败",
                            collectionStatus = SearchStatus.Failed,
                        )
                    }
                }
            } finally {
                if (generation == collectionSearchGeneration) {
                    _search.update { it.copy(loading = false) }
                }
            }
        }
    }

    private fun enabledProviders(): List<ProviderInfo> {
        val all = base.value.providers.filter { it.search }
        if (all.isEmpty()) return emptyList()
        val ids = settingsState.value.aggregation.enabledOrDefault(all.map { it.id })
        return all.filter { it.id in ids }
    }

    fun openLink(link: String) {
        val value = link.trim()
        if (value.isBlank()) return
        viewModelScope.launch {
            base.value = base.value.copy(loading = true, error = "")
            try {
                for (providerId in linkParseCandidates(value)) {
                    val cookie = cookieFor(providerId)
                    val playlist = runCatching { app.repository.parsePlaylist(providerId, cookie, value) }.getOrNull()
                    val album = if (playlist == null) {
                        runCatching { app.repository.parseAlbum(providerId, cookie, value) }.getOrNull()
                    } else {
                        null
                    }
                    val result = playlist ?: album
                    if (result != null) {
                        val kind = if (playlist != null) CollectionKind.Playlist else CollectionKind.Album
                        val source = result.item.source.ifBlank { providerId }
                        val key = collectionKey(kind, source, result.item.id)
                        showCollection(
                            CollectionUiState(
                                key = key,
                                kind = kind,
                                id = result.item.id,
                                title = result.item.name,
                                subtitle = listOf(result.item.creator, "${result.songs.size} 首").filter { it.isNotBlank() }.joinToString(" / "),
                                cover = result.item.cover,
                                source = source,
                                sourceName = providerName(source),
                                songs = result.songs,
                                album = if (kind == CollectionKind.Album) result.item.toAlbumSummary().takeIf { it.hasHeaderInfo() } else null,
                            ),
                        )
                        if (kind == CollectionKind.Album) launch { loadMoreAlbums(key) }
                        // 复制歌单链接导入 = 直接绑定为跟随平台更新的本地歌单
                        if (kind == CollectionKind.Playlist) {
                            bindPlatformPlaylist(
                                name = result.item.name,
                                provider = source,
                                remoteId = result.item.id,
                                cover = result.item.cover,
                                songs = result.songs,
                            )
                        }
                        return@launch
                    }
                    val song = runCatching { app.repository.parseSong(providerId, cookie, value) }.getOrNull()
                    if (song != null) {
                        play(song, listOf(song))
                        return@launch
                    }
                }
                base.value = base.value.copy(error = "没有识别到这个链接")
            } finally {
                base.value = base.value.copy(loading = false)
            }
        }
    }

    // 链接属于哪个平台由域名决定，不跟默认平台走；识别不出或解析失败时，按默认平台、其余可解析平台兜底
    private fun linkParseCandidates(link: String): List<String> {
        val candidates = mutableListOf<String>()
        linkProviderId(link).takeIf { it.isNotBlank() }?.let(candidates::add)
        settingsState.value.provider.takeIf { it.isNotBlank() && it !in candidates }?.let(candidates::add)
        base.value.providers
            .filter { it.parsePlaylist || it.parseAlbum || it.parseSong }
            .forEach { if (it.id !in candidates) candidates.add(it.id) }
        return candidates
    }

    // ---------- library ----------

    fun localPlaylistDetail(id: String): Flow<LocalPlaylistDetail?> =
        combine(libraryDao.playlist(id), libraryDao.entries(id)) { playlist, entries ->
            playlist?.let {
                val decoded = entries.mapNotNull { entry ->
                    runCatching { json.decodeFromString<Song>(entry.payload) }.getOrNull()
                        ?.let { song -> entry.position to song }
                }
                LocalPlaylistDetail(
                    playlist = it,
                    entries = entries,
                    songs = decoded.map { (_, song) -> song },
                    songByPosition = decoded.toMap(),
                )
            }
        }.flowOn(Dispatchers.Default)

    fun createPlaylist(name: String) {
        val value = name.trim()
        if (value.isBlank()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val id = UUID.randomUUID().toString()
            libraryDao.putPlaylist(
                PlaylistEntity(id = id, name = value, createdAt = now, updatedAt = now, dirty = true)
            )
            app.sync.onLocalChange()
            message("已创建歌单「$value」")
        }
    }

    fun renamePlaylist(id: String, name: String) {
        val value = name.trim()
        if (value.isBlank()) return
        viewModelScope.launch {
            libraryDao.renamePlaylist(id, value, System.currentTimeMillis())
            app.sync.onLocalChange()
        }
    }

    fun deletePlaylist(id: String) {
        viewModelScope.launch {
            cancelPendingReorder(id)
            libraryDao.softDelete(id, System.currentTimeMillis())
            _boundAccess.update { it - id }
            app.sync.onLocalChange()
            message("已删除歌单，可从云端恢复前先在本机保留墓碑")
        }
    }

    // 歌单增删移的位置都是读出再写回，快速连点或撤销时要串行，否则会按过期的位置改错歌
    private val playlistMutex = Mutex()

    /** 绑定歌单的可写状态（按本地歌单 id）；详情页打开时查一次，结果缓存在进程里。 */
    private val _boundAccess = MutableStateFlow<Map<String, BoundPlaylistAccess>>(emptyMap())
    val boundAccess: StateFlow<Map<String, BoundPlaylistAccess>> = _boundAccess.asStateFlow()

    /** 排序防抖：连续上下移只把最后一次完整顺序推给平台。 */
    private val reorderJobs = ConcurrentHashMap<String, Job>()

    /** 本轮排序开始前的条目快照，排序推送失败时回滚到这里。 */
    private val reorderRollback = ConcurrentHashMap<String, PlaylistSnapshot>()

    private data class PlaylistSnapshot(
        val playlist: PlaylistEntity,
        val entries: List<PlaylistEntryEntity>,
    )

    private fun launchPlaylistEdit(block: suspend CoroutineScope.() -> Unit) =
        viewModelScope.launch { playlistMutex.withLock { block() } }

    /** 打开绑定歌单时调用：判断平台是否可写、是不是当前账号自己的歌单。 */
    fun checkBoundPlaylistAccess(id: String, force: Boolean = false) {
        viewModelScope.launch {
            val playlist = libraryDao.playlistOnce(id) ?: return@launch
            if (!playlist.bound) {
                _boundAccess.update { it - id }
                return@launch
            }
            val now = System.currentTimeMillis()
            val cached = _boundAccess.value[id]
            if (!force && cached != null && !cached.checking && now - cached.checkedAt < 10 * 60_000L) return@launch
            val info = app.repository.providerInfo(playlist.linkProvider)
            if (info == null || !info.playlistWrite) {
                _boundAccess.update {
                    it + (id to BoundPlaylistAccess(supported = false, checkedAt = now))
                }
                return@launch
            }
            _boundAccess.update {
                it + (
                    id to BoundPlaylistAccess(
                        supported = true,
                        checking = true,
                        reorder = info.playlistReorder,
                        checkedAt = now,
                    )
                )
            }
            val writable = try {
                app.repository.playlistWritable(
                    playlist.linkProvider,
                    cookieFor(playlist.linkProvider),
                    playlist.linkId,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            _boundAccess.update {
                it + (
                    id to BoundPlaylistAccess(
                        supported = true,
                        writable = writable ?: true,
                        reorder = info.playlistReorder,
                        checkedAt = now,
                    )
                )
            }
        }
    }

    private fun playlistAccess(id: String): BoundPlaylistAccess? = _boundAccess.value[id]

    private fun platformSupportsReorder(playlist: PlaylistEntity): Boolean =
        app.repository.providerInfo(playlist.linkProvider)?.playlistReorder == true

    private enum class PlaylistWriteMode { Local, Platform, Unknown }

    /**
     * 编辑绑定歌单时走哪条路。[Unknown] 是绑定信息指向一个不存在的平台（数据坏了或平台被移除），
     * 这种情况不能再按老逻辑静默解绑，否则用户会莫名其妙丢绑定。
     */
    private fun playlistWriteMode(playlist: PlaylistEntity): PlaylistWriteMode {
        if (!playlist.bound) return PlaylistWriteMode.Local
        val info = app.repository.providerInfo(playlist.linkProvider)
        val mode = when {
            info == null -> PlaylistWriteMode.Unknown
            info.playlistWrite -> PlaylistWriteMode.Platform
            else -> PlaylistWriteMode.Local
        }
        AppLog.d(
            "PlaylistWrite",
            "mode=$mode playlist=${playlist.id} provider=${playlist.linkProvider} link=${playlist.linkId} " +
                "write=${info?.playlistWrite} reorder=${info?.playlistReorder}",
        )
        return mode
    }

    fun addSongToPlaylist(playlistId: String, song: Song) =
        addSongsToPlaylist(playlistId, listOf(song))

    /**
     * 批量加入现有歌单。绑定且平台可写时先解析成平台曲目并写平台，成功后才算数；
     * 平台没有写接口（或者没绑定）时维持原来的“编辑即解绑”。
     */
    fun addSongsToPlaylist(playlistId: String, songs: List<Song>) {
        if (songs.isEmpty()) return
        launchPlaylistEdit { addSongsLocked(playlistId, songs, ::message) }
    }

    /**
     * [addSongsToPlaylist] 的本体，调用方已经拿着 [playlistMutex]。提示交给 [report]：平常就是外壳的 Snackbar，
     * 「加到歌单」面板换成自己收着（见 [EditSink]）。加进去了返回 true。
     */
    private suspend fun addSongsLocked(
        playlistId: String,
        songs: List<Song>,
        report: EditReport,
        recommendation: PlaylistRecommendation? = null,
    ): Boolean {
        val playlist = libraryDao.playlistOnce(playlistId) ?: return false
        if (playlist.deletedAt != null) return false
        if (recommendation != null && !recommendation.matches(playlist, cookieFor(playlist.linkProvider))) {
            report("账号或歌单有变化，请重新推荐", true)
            return false
        }
        when (playlistWriteMode(playlist)) {
            PlaylistWriteMode.Local -> {
                if (recommendation != null) {
                    if (playlist.bound) return false
                    // 与同步写库互斥，防止在校验后刚好绑定到平台时走入普通编辑的解绑路径。
                    return app.database.withTransaction {
                        if (!recommendation.matches(libraryDao.playlistOnce(playlistId), "")) {
                            report("歌单有变化，请重新推荐", true)
                            false
                        } else addSongsToLocalPlaylist(playlist, songs, report)
                    }
                }
                return addSongsToLocalPlaylist(playlist, songs, report)
            }
            PlaylistWriteMode.Unknown -> {
                report("无法识别绑定的平台：${playlist.linkProvider}", true)
                return false
            }
            PlaylistWriteMode.Platform -> Unit
        }
        if (playlistAccess(playlistId)?.writable == false) {
            report("这是收藏的歌单，不能修改", true)
            return false
        }
        if (recommendation != null && reorderJobs.containsKey(playlistId)) {
            report("歌单正在排序，请稍后重试", true)
            return false
        }
        if (recommendation == null && !flushPendingReorder(playlistId)) return false
        val entries = libraryDao.entriesOnce(playlistId)
        val distinct = songs.distinctBy { it.key }
        val candidates = distinct.filter { song -> entries.none { it.songKey == song.key } }
        val alreadyIn = if (distinct.size == 1) "这首歌已经在「${playlist.name}」里" else "所选歌曲都已经在「${playlist.name}」里"
        if (candidates.isEmpty()) {
            report(alreadyIn, false)
            return false
        }
        val provider = playlist.linkProvider
        val cookie = cookieFor(provider)
        val resolved = mutableListOf<Song>()
        var present = 0
        for (song in candidates) {
            val target = resolveForPlaylistWrite(song, provider, cookie) ?: continue
            // 写进去的是平台版本，key 和正在放的这首不一样；记下来，面板的勾和按钮的“已加入”才认得出
            if (target.key != song.key) rememberPlaylistAlias(song.key, target.key)
            if (entries.any { it.songKey == target.key } || resolved.any { it.key == target.key }) {
                present++
                continue
            }
            resolved += target
        }
        if (resolved.isEmpty()) {
            // 平台版本本来就在歌单里，不是“没找到”
            if (present > 0) report(alreadyIn, false) else report("这些歌在${providerLabel(provider)}里都没找到", true)
            return false
        }
        // 跨平台匹配可能花几秒，期间切换账号或重新绑定都不能继续写入。
        if (recommendation != null) {
            val live = try {
                app.repository.playlistSongs(provider, cookie, playlist.linkId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                report("无法核对平台歌单，请稍后重试", true)
                return false
            }
            if (live.any { it.key == resolved.single().key }) {
                report(alreadyIn, false)
                return false
            }
            if (!canRecommend(playlist, cookie)) {
                report("无法确认平台歌单可写，请重新推荐", true)
                return false
            }
            val current = app.settings.cookieSnapshot().cookies[provider].orEmpty()
            if (current != cookie || !recommendation.matches(libraryDao.playlistOnce(playlistId), current)) {
                report("账号或歌单有变化，请重新推荐", true)
                return false
            }
        }
        val snapshot = PlaylistSnapshot(playlist, entries)
        // 加歌默认落到最上面（像网易云那样）；平台不认整单顺序的（网易云只能追加）照旧加到最后
        // 推荐只获准添加一首，避免用整单排序覆盖平台上刚发生的编辑。
        val atTop = recommendation == null && platformSupportsReorder(playlist)
        if (recommendation == null) writeEntries(
            playlistId,
            if (atTop) {
                prependPlaylistEntries(playlistId, entries, resolved, ::entryOf)
            } else {
                entries + resolved.mapIndexed { index, song -> entryOf(playlistId, entries.size + index, song) }
            },
        )
        AppLog.i("PlaylistWrite", "add start provider=$provider link=${playlist.linkId} songs=${resolved.size}")
        try {
            app.repository.addPlaylistTracks(provider, cookie, playlist.linkId, resolved)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (recommendation != null) {
                report("无法确认平台是否已加入，请先核对歌单", true)
                return false
            }
            AppLog.w("PlaylistWrite", "add failed provider=$provider link=${playlist.linkId}: ${error.message}")
            restoreSnapshot(snapshot)
            report(writeErrorMessage(playlist, "添加", error), true)
            return false
        }
        // 平台的 add 只认追加，要“在最上”还得把新顺序整单写回去
        if (recommendation != null) {
            // 平台确认后才合入最新本地副本，避免失败回滚或网络等待覆盖同步期间的更改。
            val current = app.settings.cookieSnapshot().cookies[provider].orEmpty()
            val updated = app.database.withTransaction {
                if (!recommendation.matches(libraryDao.playlistOnce(playlistId), current)) return@withTransaction false
                val latest = libraryDao.entriesOnce(playlistId)
                val song = resolved.single()
                if (latest.none { it.songKey == song.key }) {
                    writeEntries(playlistId, latest + entryOf(playlistId, latest.size, song))
                }
                commitBoundWrite(playlistId)
                true
            }
            if (updated) scheduleBoundReload(playlistId)
            report("已加入「${playlist.name}」", false)
            return true
        }
        if (atTop) pushBoundReorder(playlistId, playlist, "添加", report)
        AppLog.i("PlaylistWrite", "add ok provider=$provider link=${playlist.linkId} songs=${resolved.size}")
        commitBoundWrite(playlistId)
        scheduleBoundReload(playlistId)
        val skipped = songs.size - resolved.size
        val text = buildString {
            append("已加入 ${resolved.size} 首到「${playlist.name}」")
            if (skipped > 0) append("，$skipped 首没找到或已存在")
        }
        addedMessage(text, resolved, report)
        return true
    }

    private suspend fun addSongsToLocalPlaylist(playlist: PlaylistEntity, songs: List<Song>, report: EditReport): Boolean {
        unbindIfBound(playlist.id, report)
        val entries = libraryDao.entriesOnce(playlist.id)
        val candidates = songs.distinctBy { it.key }.filter { song -> entries.none { it.songKey == song.key } }
        if (candidates.isEmpty()) {
            report(
                if (songs.distinctBy { it.key }.size == 1) "这首歌已经在「${playlist.name}」里"
                else "所选歌曲都已经在「${playlist.name}」里",
                false,
            )
            return false
        }
        libraryDao.replaceEntries(
            playlist.id,
            prependPlaylistEntries(playlist.id, entries, candidates, ::entryOf),
        )
        libraryDao.markDirty(playlist.id, System.currentTimeMillis())
        app.sync.onLocalChange()
        val skipped = songs.size - candidates.size
        addedMessage(
            if (skipped > 0) "已加入 ${candidates.size} 首，$skipped 首已存在" else "已把 ${candidates.size} 首加入「${playlist.name}」",
            candidates,
            report,
        )
        return true
    }

    /** 批量导入到新建歌单（歌单链接导入、多选“新建歌单”都走这里）。 */
    fun addSongsToNewPlaylist(name: String, songs: List<Song>) {
        val value = name.trim()
        if (songs.isEmpty() || value.isBlank()) return
        launchPlaylistEdit { createPlaylistLocked(value, songs, ::message) }
    }

    private suspend fun createPlaylistLocked(name: String, songs: List<Song>, report: EditReport) {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        libraryDao.putPlaylist(
            PlaylistEntity(id = id, name = name, createdAt = now, updatedAt = now, dirty = true)
        )
        libraryDao.replaceEntries(
            id,
            songs.distinctBy { it.key }.mapIndexed { index, song ->
                PlaylistEntryEntity(id, index, song.key, json.encodeToString(song.forStorage()))
            },
        )
        app.sync.onLocalChange()
        addedMessage("已创建歌单「$name」，加入 ${songs.size} 首", songs.distinctBy { it.key }, report)
    }

    /** 批量移除歌单条目：一次重排，避免逐条删除时位置错位。 */
    fun removePlaylistEntries(playlistId: String, positions: List<Int>) {
        if (positions.isEmpty()) return
        launchPlaylistEdit { removeEntriesLocked(playlistId, positions.toHashSet(), ::message) }
    }

    /** [removePlaylistEntries] 的本体，调用方已经拿着 [playlistMutex]；提示同 [addSongsLocked]。移出了返回 true。 */
    private suspend fun removeEntriesLocked(playlistId: String, doomed: Set<Int>, report: EditReport): Boolean {
        val playlist = libraryDao.playlistOnce(playlistId) ?: return false
        val entries = libraryDao.entriesOnce(playlistId)
        val doomedEntries = entries.filter { it.position in doomed }
        if (doomedEntries.isEmpty()) return false
        when (playlistWriteMode(playlist)) {
            PlaylistWriteMode.Local -> {
                removeEntriesLocally(playlistId, doomed, report)
                return true
            }
            PlaylistWriteMode.Unknown -> {
                report("无法识别绑定的平台：${playlist.linkProvider}", true)
                return false
            }
            PlaylistWriteMode.Platform -> Unit
        }
        if (playlistAccess(playlistId)?.writable == false) {
            report("这是收藏的歌单，不能修改", true)
            return false
        }
        if (!flushPendingReorder(playlistId)) return false
        val snapshot = PlaylistSnapshot(playlist, entries)
        val kept = entries.filterNot { it.position in doomed }
            .withIndex()
            .map { (index, entry) -> entry.copy(position = index) }
        writeEntries(playlistId, kept)
        val platformSongs = doomedEntries.mapNotNull(::decodeEntrySong)
            .filter { it.source == playlist.linkProvider }
        if (platformSongs.isNotEmpty()) {
            AppLog.i(
                "PlaylistWrite",
                "remove start provider=${playlist.linkProvider} link=${playlist.linkId} songs=${platformSongs.size}",
            )
            try {
                app.repository.removePlaylistTracks(
                    playlist.linkProvider,
                    cookieFor(playlist.linkProvider),
                    playlist.linkId,
                    platformSongs,
                )
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                AppLog.w(
                    "PlaylistWrite",
                    "remove failed provider=${playlist.linkProvider} link=${playlist.linkId}: ${error.message}",
                )
                restoreSnapshot(snapshot)
                report(writeErrorMessage(playlist, "移除", error), true)
                return false
            }
            AppLog.i("PlaylistWrite", "remove ok provider=${playlist.linkProvider} link=${playlist.linkId}")
        }
        commitBoundWrite(playlistId)
        scheduleBoundReload(playlistId)
        return true
    }

    fun removePlaylistEntry(playlistId: String, position: Int) =
        removePlaylistEntries(playlistId, listOf(position))

    private suspend fun removeEntriesLocally(playlistId: String, positions: Set<Int>, report: EditReport) {
        unbindIfBound(playlistId, report)
        val entries = libraryDao.entriesOnce(playlistId)
        libraryDao.replaceEntries(
            playlistId,
            entries.filterNot { it.position in positions }
                .withIndex()
                .map { (index, entry) -> entry.copy(position = index) },
        )
        libraryDao.markDirty(playlistId, System.currentTimeMillis())
        app.sync.onLocalChange()
    }

    // ---------- 播放页「加到歌单」面板 ----------

    /**
     * 加歌单时解析出来的平台版本：正在放的这首 key → 写进绑定歌单的平台曲目 key。只在进程里记，
     * 聚合库里没合并过的（靠搜索匹配到的）也能认出“已经加过”。
     */
    private val playlistAliases = MutableStateFlow<Map<String, Set<String>>>(emptyMap())

    private fun rememberPlaylistAlias(songKey: String, targetKey: String) {
        playlistAliases.update { it + (songKey to (it[songKey].orEmpty() + targetKey)) }
    }

    /** 这首歌在歌单里可能用的 key：自己，加上聚合库里合并到同一首的其他平台版本（绑定歌单写回时存的是平台版本）。 */
    private suspend fun sameSongKeys(song: Song): Set<String> = withContext(Dispatchers.IO) {
        val siblings = runCatching {
            val canonical = app.database.aggregate().source(song.key) ?: return@runCatching emptyList()
            app.database.aggregate().sources(canonical.canonicalId).map { it.sourceKey }
        }.getOrDefault(emptyList())
        (siblings + song.key).toSet()
    }

    /** 这首（含同一首的其他平台版本）在哪些自建歌单里：播放页「加到歌单」按钮的图标和面板的勾都看它。 */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun playlistsContaining(song: Song): Flow<Set<String>> = kotlinx.coroutines.flow.flow {
        val base = sameSongKeys(song)
        emitAll(
            playlistAliases
                .map { aliases -> base + aliases[song.key].orEmpty() }
                .distinctUntilChanged()
                .flatMapLatest { keys -> libraryDao.playlistsWithSongs(keys.toList()) }
                .map { it.toSet() },
        )
    }.distinctUntilChanged()

    /**
     * 面板里点一下加入这一首。规则和 [addSongsToPlaylist] 一样（绑定且平台可写的写回平台，平台没有写接口的改了就解绑），
     * 只是提示不走外壳的 Snackbar——面板是单独的窗口，盖着它，看不见也点不到撤销——而是作为结果交回面板显示。
     * 在 viewModelScope 里跑：面板关了，写平台也照样做完，不会写一半。
     */
    fun addSongToPlaylistQuietly(playlistId: String, song: Song): Deferred<PlaylistEditResult> = viewModelScope.async {
        playlistMutex.withLock {
            val sink = EditSink()
            sink.result(addSongsLocked(playlistId, listOf(song), sink))
        }
    }

    /** 面板里点一下移出这一首（同一首的其他平台版本也算），结果带上原条目，撤销时按原位置插回。 */
    fun removeSongFromPlaylistQuietly(playlistId: String, song: Song): Deferred<PlaylistEditResult> = viewModelScope.async {
        val keys = sameSongKeys(song) + playlistAliases.value[song.key].orEmpty()
        playlistMutex.withLock {
            val doomed = libraryDao.entriesOnce(playlistId).filter { it.songKey in keys }
            if (doomed.isEmpty()) return@withLock PlaylistEditResult(changed = false)
            val sink = EditSink()
            val changed = removeEntriesLocked(playlistId, doomed.mapTo(HashSet()) { it.position }, sink)
            sink.result(changed, removed = if (changed) doomed else emptyList())
        }
    }

    /** 面板顶上的「新建歌单」：建好直接把这首放进去，面板不关。 */
    fun createPlaylistWithSongQuietly(name: String, song: Song): Deferred<PlaylistEditResult> = viewModelScope.async {
        val value = name.trim()
        if (value.isBlank()) return@async PlaylistEditResult(changed = false)
        playlistMutex.withLock {
            val sink = EditSink()
            createPlaylistLocked(value, listOf(song), sink)
            sink.result(true)
        }
    }

    /** myHarness 的临时歌单保存为本地歌单；结果交回调用方显示，不重复弹 Snackbar。 */
    fun createPlaylistWithSongsQuietly(name: String, songs: List<Song>): Deferred<PlaylistEditResult> = viewModelScope.async {
        val value = name.trim()
        if (value.isBlank() || songs.isEmpty()) return@async PlaylistEditResult(changed = false)
        playlistMutex.withLock {
            val sink = EditSink()
            createPlaylistLocked(value, songs, sink)
            sink.result(true)
        }
    }

    /** 面板收提示用：成功的那句面板自己按歌单写，这里只留没改成的原因（失败优先）。 */
    private class EditSink : EditReport {
        private var text = ""
        private var error = false

        override fun invoke(text: String, error: Boolean) {
            if (error || !this.error) {
                this.text = text
                this.error = error
            }
        }

        fun result(changed: Boolean, removed: List<PlaylistEntryEntity> = emptyList()) =
            PlaylistEditResult(changed = changed, text = text, error = error, removed = removed)
    }

    fun movePlaylistEntry(playlistId: String, position: Int, delta: Int) {
        launchPlaylistEdit {
            val playlist = libraryDao.playlistOnce(playlistId) ?: return@launchPlaylistEdit
            val source = libraryDao.entriesOnce(playlistId).toMutableList()
            val index = source.indexOfFirst { it.position == position }
            if (index < 0) return@launchPlaylistEdit
            val target = (index + delta).coerceIn(0, source.lastIndex)
            if (target == index) return@launchPlaylistEdit
            val entries = source.toMutableList()
            val item = entries.removeAt(index)
            entries.add(target, item)
            when (playlistWriteMode(playlist)) {
                PlaylistWriteMode.Local -> {
                    unbindIfBound(playlistId)
                    libraryDao.replaceEntries(playlistId, entries.withIndex().map { (i, entry) -> entry.copy(position = i) })
                    libraryDao.markDirty(playlistId, System.currentTimeMillis())
                    app.sync.onLocalChange()
                    return@launchPlaylistEdit
                }
                PlaylistWriteMode.Unknown -> {
                    message("无法识别绑定的平台：${playlist.linkProvider}", error = true)
                    return@launchPlaylistEdit
                }
                PlaylistWriteMode.Platform -> Unit
            }
            if (playlistAccess(playlistId)?.writable == false) {
                message("这是收藏的歌单，不能修改", error = true)
                return@launchPlaylistEdit
            }
            if (!platformSupportsReorder(playlist)) {
                message("${providerLabel(playlist.linkProvider)}不支持调整歌单顺序", error = true)
                return@launchPlaylistEdit
            }
            if (reorderRollback[playlistId] == null) {
                reorderRollback[playlistId] = PlaylistSnapshot(playlist, source)
            }
            libraryDao.replaceEntries(playlistId, entries.withIndex().map { (i, entry) -> entry.copy(position = i) })
            libraryDao.markDirty(playlistId, System.currentTimeMillis())
            scheduleReorderPush(playlistId)
        }
    }

    fun searchLibrarySongs(query: String, providerId: String? = null) {
        val value = query.trim()
        if (value.isBlank()) {
            _librarySearch.value = LibrarySearchUiState()
            return
        }
        val generation = ++librarySearchGeneration
        _librarySearch.value = LibrarySearchUiState(query = value, loading = true)
        viewModelScope.launch {
            val providerId = providerId?.takeIf { it.isNotBlank() } ?: settingsState.value.provider
            val result = runCatching { app.repository.searchSongs(providerId, cookieFor(providerId), value) }
            if (generation != librarySearchGeneration) return@launch
            _librarySearch.value = LibrarySearchUiState(
                query = value,
                results = result.getOrDefault(emptyList()),
                loading = false,
                error = result.exceptionOrNull()?.message.orEmpty(),
            )
        }
    }

    fun clearLibrarySearch() {
        librarySearchGeneration++
        _librarySearch.value = LibrarySearchUiState()
    }

    /** 撤销“移出歌单”：把原条目插回原位置。绑定歌单会反向写平台，能排序的平台再恢复位置。 */
    fun insertPlaylistEntry(playlistId: String, position: Int, songKey: String, payload: String) {
        launchPlaylistEdit {
            val playlist = libraryDao.playlistOnce(playlistId) ?: return@launchPlaylistEdit
            val entries = libraryDao.entriesOnce(playlistId)
            if (entries.any { it.songKey == songKey }) return@launchPlaylistEdit
            when (playlistWriteMode(playlist)) {
                PlaylistWriteMode.Local -> {
                    insertEntryLocally(playlistId, position, songKey, payload)
                    return@launchPlaylistEdit
                }
                PlaylistWriteMode.Unknown -> {
                    message("无法识别绑定的平台：${playlist.linkProvider}", error = true)
                    return@launchPlaylistEdit
                }
                PlaylistWriteMode.Platform -> Unit
            }
            if (playlistAccess(playlistId)?.writable == false) {
                message("这是收藏的歌单，不能修改", error = true)
                return@launchPlaylistEdit
            }
            if (!flushPendingReorder(playlistId)) return@launchPlaylistEdit
            val original = decodeEntrySong(PlaylistEntryEntity(playlistId, position, songKey, payload))
                ?: return@launchPlaylistEdit
            val target = resolveForPlaylistWrite(original, playlist.linkProvider, cookieFor(playlist.linkProvider))
                ?: run {
                    message("这首歌在${providerLabel(playlist.linkProvider)}里找不到", error = true)
                    return@launchPlaylistEdit
                }
            if (entries.any { it.songKey == target.key }) {
                message("这首歌已经在「${playlist.name}」里")
                return@launchPlaylistEdit
            }
            val index = position.coerceIn(0, entries.size)
            val updated = entries.toMutableList()
            updated.add(index, entryOf(playlistId, index, target))
            val snapshot = PlaylistSnapshot(playlist, entries)
            writeEntries(playlistId, updated.withIndex().map { (i, entry) -> entry.copy(position = i) })
            try {
                app.repository.addPlaylistTracks(
                    playlist.linkProvider,
                    cookieFor(playlist.linkProvider),
                    playlist.linkId,
                    listOf(target),
                )
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                restoreSnapshot(snapshot)
                message(writeErrorMessage(playlist, "撤销", error), error = true)
                return@launchPlaylistEdit
            }
            pushBoundReorder(playlistId, playlist, "加回", ::message)
            commitBoundWrite(playlistId)
            scheduleBoundReload(playlistId)
        }
    }

    private suspend fun insertEntryLocally(playlistId: String, position: Int, songKey: String, payload: String) {
        unbindIfBound(playlistId)
        val entries = libraryDao.entriesOnce(playlistId).toMutableList()
        if (entries.any { it.songKey == songKey }) return
        val index = position.coerceIn(0, entries.size)
        entries.add(index, PlaylistEntryEntity(playlistId, index, songKey, payload))
        libraryDao.replaceEntries(playlistId, entries.withIndex().map { (i, entry) -> entry.copy(position = i) })
        libraryDao.markDirty(playlistId, System.currentTimeMillis())
        app.sync.onLocalChange()
    }

    // ---------- 绑定歌单写回平台 ----------

    private fun entryOf(playlistId: String, position: Int, song: Song) = PlaylistEntryEntity(
        playlistId = playlistId,
        position = position,
        songKey = song.key,
        payload = json.encodeToString(song.forStorage()),
    )

    private fun decodeEntrySong(entry: PlaylistEntryEntity): Song? =
        runCatching { json.decodeFromString<Song>(entry.payload) }.getOrNull()

    private fun providerLabel(providerId: String): String =
        app.repository.providerInfo(providerId)?.name ?: providerId

    /**
     * 把本机的当前顺序整单写回平台。平台的增删都只认追加，加歌“落到最上面”、调整顺序都靠这一步；
     * 失败不否决已经成功的增删（歌确实加进去了），只提示一句顺序没同步。
     * 条目里混了非本平台的歌时整体跳过：SeqSonglist 这类接口收的是整单名单，漏谁就是从平台删掉谁。
     */
    private suspend fun pushBoundReorder(
        playlistId: String,
        playlist: PlaylistEntity,
        action: String,
        report: EditReport,
    ) {
        if (!platformSupportsReorder(playlist)) return
        val entries = libraryDao.entriesOnce(playlistId)
        if (entries.isEmpty()) return
        if (entries.any { decodeEntrySong(it)?.source != playlist.linkProvider }) {
            AppLog.w("PlaylistWrite", "reorder skipped: mixed sources playlist=${playlist.id}")
            return
        }
        val all = entries.mapNotNull(::decodeEntrySong)
        if (all.size < 2) return
        AppLog.i(
            "PlaylistWrite",
            "reorder start provider=${playlist.linkProvider} link=${playlist.linkId} songs=${all.size}",
        )
        try {
            app.repository.reorderPlaylistTracks(
                playlist.linkProvider,
                cookieFor(playlist.linkProvider),
                playlist.linkId,
                all,
            )
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            AppLog.w(
                "PlaylistWrite",
                "reorder failed provider=${playlist.linkProvider} link=${playlist.linkId}: ${error.message}",
            )
            report("已$action，但顺序没能同步到平台", true)
            return
        }
        AppLog.i("PlaylistWrite", "reorder ok provider=${playlist.linkProvider} songs=${all.size}")
    }

    /** 把任意来源的歌曲解析成目标平台的曲目：同源直接过，其次查已合并的音源，最后严格搜索匹配。 */
    private suspend fun resolveForPlaylistWrite(song: Song, providerId: String, cookie: String): Song? {
        if (song.source == providerId) return song
        runCatching {
            val canonical = app.database.aggregate().source(song.key) ?: return@runCatching null
            app.database.aggregate().sources(canonical.canonicalId)
                .firstOrNull { it.providerId == providerId }
                ?.let { json.decodeFromString<Song>(it.payload) }
        }.getOrNull()?.let { return it }
        val keyword = listOf(song.name, song.artist).filter { it.isNotBlank() }.joinToString(" ")
        if (keyword.isBlank()) return null
        val candidates = try {
            app.repository.searchSongs(providerId, cookie, keyword)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            emptyList()
        }
        return TrackMatcher.bestMatch(song, providerId, candidates, 0.92f).song
    }

    private fun writeErrorMessage(playlist: PlaylistEntity, action: String, error: Throwable): String {
        val name = providerLabel(playlist.linkProvider)
        return when ((error as? PlaylistWriteException)?.failure) {
            PlaylistWriteFailure.NotLoggedIn -> "请先登录${name}再修改歌单"
            PlaylistWriteFailure.NotOwner -> "这是收藏的歌单，不能修改"
            PlaylistWriteFailure.SongNotFound -> "这首歌在${name}里找不到"
            PlaylistWriteFailure.Unsupported -> "${name}暂不支持${action}歌单"
            else -> "${action}失败：${error.message?.takeIf { it.isNotBlank() } ?: "平台没有响应"}"
        }
    }

    private suspend fun writeEntries(playlistId: String, entries: List<PlaylistEntryEntity>) {
        libraryDao.replaceEntries(playlistId, entries)
        libraryDao.markDirty(playlistId, System.currentTimeMillis())
    }

    private suspend fun restoreSnapshot(snapshot: PlaylistSnapshot) {
        libraryDao.replaceEntries(snapshot.playlist.id, snapshot.entries)
        libraryDao.putPlaylist(snapshot.playlist)
        // 写平台前本地已经改过；回滚后让同步看到恢复后的内容，避免云端留着失败的那次修改
        app.sync.onLocalChange()
    }

    /** 平台写成功后把绑定时间推到当前；不改动已经写好的本地条目。 */
    private suspend fun commitBoundWrite(playlistId: String) {
        val latest = libraryDao.playlistOnce(playlistId) ?: return
        val now = System.currentTimeMillis()
        libraryDao.putPlaylist(latest.copy(linkSyncedAt = now, updatedAt = now, dirty = true))
        app.sync.onLocalChange()
    }

    /** 写完后过几秒静默回读一次，平台对顺序/去重的处理以平台为准；失败就保留本地内容。 */
    private fun scheduleBoundReload(playlistId: String) {
        viewModelScope.launch {
            delay(2_500)
            refreshBoundPlaylist(playlistId, force = true)
        }
    }

    private fun cancelPendingReorder(playlistId: String) {
        reorderJobs.remove(playlistId)?.cancel()
        reorderRollback.remove(playlistId)
    }

    private fun scheduleReorderPush(playlistId: String) {
        reorderJobs.remove(playlistId)?.cancel()
        reorderJobs[playlistId] = viewModelScope.launch {
            delay(500)
            launchPlaylistEdit { pushReorder(playlistId) }
        }
    }

    /** 有未推送的排序时先推完，再做增删或撤销，避免平台顺序被旧快照覆盖。 */
    private suspend fun flushPendingReorder(playlistId: String): Boolean {
        val job = reorderJobs.remove(playlistId) ?: return true
        job.cancel()
        return pushReorder(playlistId)
    }

    /** 把本地当前顺序整表写回平台；失败时恢复这轮排序开始前的条目。 */
    private suspend fun pushReorder(playlistId: String): Boolean {
        val snapshot = reorderRollback[playlistId] ?: return true
        val playlist = libraryDao.playlistOnce(playlistId)
        if (playlist == null || playlist.deletedAt != null || !playlist.bound) {
            reorderRollback.remove(playlistId)
            reorderJobs.remove(playlistId)
            return true
        }
        val entries = libraryDao.entriesOnce(playlistId)
        // 只把平台认识的曲目按相对顺序写回去；本地特有的旧条目留在本机，不影响平台排序
        val songs = entries.mapNotNull(::decodeEntrySong)
            .filter { it.source == playlist.linkProvider }
        if (songs.size < 2) {
            reorderRollback.remove(playlistId)
            reorderJobs.remove(playlistId)
            return true
        }
        // QQ 的 SeqSonglist 要求提交全量顺序，提交不全会打乱未提交的歌曲；酷狗同理。
        // 本地集合和平台不一致（另一台设备刚改过）时先不写，让用户手动同步。
        val platformSongs = try {
            app.repository.playlistSongs(
                playlist.linkProvider,
                cookieFor(playlist.linkProvider),
                playlist.linkId,
            )
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            restoreSnapshot(snapshot)
            reorderRollback.remove(playlistId)
            reorderJobs.remove(playlistId)
            message(writeErrorMessage(playlist, "调整顺序", error), error = true)
            return false
        }
        if (platformSongs.map { it.key }.toSet() != entries.map { it.songKey }.toSet()) {
            restoreSnapshot(snapshot)
            reorderRollback.remove(playlistId)
            reorderJobs.remove(playlistId)
            message("歌单已在其他设备变化，请先同步再调整顺序", error = true)
            return false
        }
        try {
            app.repository.reorderPlaylistTracks(
                playlist.linkProvider,
                cookieFor(playlist.linkProvider),
                playlist.linkId,
                songs,
            )
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            restoreSnapshot(snapshot)
            reorderRollback.remove(playlistId)
            reorderJobs.remove(playlistId)
            message(writeErrorMessage(playlist, "调整顺序", error), error = true)
            return false
        }
        reorderRollback.remove(playlistId)
        reorderJobs.remove(playlistId)
        commitBoundWrite(playlistId)
        scheduleBoundReload(playlistId)
        return true
    }

    fun clearPlayHistory() = viewModelScope.launch {
        history.value.forEach { app.database.dao().remove("history", it.key) }
    }

    // ---------------- 听歌统计 ----------------

    fun loadListeningStats(period: StatsPeriod) {
        _listeningStats.update { it.copy(period = period, loading = true, error = "") }
        listeningStatsJob?.cancel()
        listeningStatsJob = viewModelScope.launch {
            val result = runCatching { ListeningStatsRepository.load(playStatsDao, period, statsZone) }
            _listeningStats.update { current ->
                if (current.period != period) {
                    current
                } else {
                    current.copy(
                        loading = false,
                        data = result.getOrNull(),
                        error = result.exceptionOrNull()?.message.orEmpty(),
                    )
                }
            }
        }
    }

    fun playStatsSong(trackKey: String) = viewModelScope.launch {
        val payload = playStatsDao.trackSnapshot(trackKey)?.payload
        if (payload.isNullOrBlank()) {
            message("这首歌的播放快照不在了，可以在搜索里重新找")
            return@launch
        }
        val song = runCatching { json.decodeFromString<Song>(payload) }.getOrNull()
        if (song == null) {
            message("播放快照解析失败，可以在搜索里重新找")
            return@launch
        }
        play(song, listOf(song))
    }

    fun setListeningStatsEnabled(value: Boolean) = viewModelScope.launch {
        if (!value) playStats.stop()
        app.settings.listeningStatsEnabled(value)
    }

    fun clearListeningStats() = viewModelScope.launch {
        playStatsDao.clearEvents()
        playStatsDao.clearSnapshots()
        _listeningStats.update { it.copy(data = null, loading = false, error = "") }
    }

    fun exportListeningStats(
        period: StatsPeriod,
        format: StatsFormat,
        onResult: (Result<String>) -> Unit,
    ) = viewModelScope.launch {
        val result = runCatching {
            withContext(Dispatchers.IO) {
                StatsExport.export(getApplication(), playStatsDao, period, format, statsZone)
            }
        }
        onResult(result)
    }

    /** 最近播放删掉一条。只在本机、不进同步，也就不留墓碑；撤销按原时间写回（[restoreSavedSongs]）。 */
    fun removePlayHistory(key: String) = viewModelScope.launch {
        app.database.dao().remove("history", key)
    }

    /** 撤销取消收藏 / 清除记录：按原时间写回。 */
    fun restoreSavedSongs(songs: List<SavedSong>) = viewModelScope.launch {
        val dao = app.database.dao()
        songs.forEach {
            dao.clearTombstone(it.bucket, it.key)
            dao.save(it)
        }
        if (songs.any { it.bucket == "favorite" }) app.sync.onLocalChange()
    }

    internal fun supportsNativeFavorite(providerId: String): Boolean = app.repository.supportsCollect(providerId)

    internal suspend fun favoritePlaylistChoices(providerId: String, cookie: String): List<Playlist> {
        val provider = NativeProviders.get(providerId)?.takeIf { it.canChooseFavoritePlaylist() }
            ?: throw FavoriteSyncIssue("这个音源暂不支持指定歌单")
        if (cookie.isBlank()) throw FavoriteSyncIssue("请先登录${provider.info.name}")
        return provider.favoriteSyncPlaylists(cookie)
    }

    internal suspend fun saveFavoriteSync(
        providerId: String,
        mode: FavoriteSyncMode,
        playlist: Playlist?,
        cookie: String,
    ) {
        val preference = if (mode == FavoriteSyncMode.Playlist) {
            require(playlist != null && playlist.source == providerId && playlist.id.isNotBlank())
            val provider = NativeProviders.get(providerId)?.takeIf { it.canChooseFavoritePlaylist() }
                ?: throw FavoriteSyncIssue("这个音源暂不支持指定歌单")
            if (cookie.isBlank() || app.settings.cookieSnapshot().cookies[providerId] != cookie) {
                throw FavoriteSyncIssue("账号有变化，请重新打开设置")
            }
            when (provider.playlistWritable(cookie, playlist.id)) {
                true -> Unit
                false -> throw FavoriteSyncIssue("目标歌单已不可修改，请重新选择")
                null -> throw FavoriteSyncIssue("无法确认目标歌单可写，请检查网络和登录")
            }
            FavoriteSyncPreference(mode, playlist.id, playlist.name, favoriteCredentialFingerprint(cookie))
        } else {
            FavoriteSyncPreference(mode)
        }
        if (!app.settings.saveFavoriteSync(providerId, preference)) {
            throw FavoriteSyncIssue("账号有变化，请重新打开设置")
        }
    }

    internal suspend fun saveAiSettings(settings: AiSettings) {
        app.settings.saveAiSettings(settings)
    }

    /** 面板和找歌向导共用候选。普通手动编辑可选择解绑，推荐路径绝不替用户解绑。 */
    internal suspend fun aiSuggestPlaylist(
        song: Song,
        excluded: Set<String> = emptySet(),
        approved: AiSettings? = null,
        stillAllowed: () -> Boolean = { true },
    ): PlaylistRecommendation? {
        val settings = approved ?: app.classificationSettings()
        if (!settings.enabled) throw AiSuggestionException("请先在设置的 AI 助手中开启歌单分类")
        val containing = playlistsContaining(song).first()
        val cookies = app.settings.cookieSnapshot().cookies
        val targets = linkedMapOf<String, PlaylistEntity>()
        val inputs = mutableListOf<AiPlaylistInput>()
        for (playlist in libraryDao.playlists().first()) {
            if (playlist.id in containing || playlist.id in excluded || playlist.deletedAt != null) continue
            if (!canRecommend(playlist, cookies[playlist.linkProvider].orEmpty())) continue
            val entries = libraryDao.entriesOnce(playlist.id)
            val tracks = entries.asSequence().take(24).mapNotNull(::decodeEntrySong)
                .map { "${it.name} - ${it.artist}" }.toList()
            inputs += AiPlaylistInput(playlist.id, playlist.name, entries.size, tracks)
            targets[playlist.id] = playlist
            if (inputs.size == AiCandidates.MAX_PLAYLISTS) break
        }
        val candidates = AiCandidates.build(inputs)
        if (candidates.isEmpty()) return null
        val result = AiClient().suggest(settings, AiSong(song.name, song.artist, song.album), candidates) {
            app.classificationSettings() == settings && stillAllowed() && targets.values.all { target ->
                !target.bound || cookies[target.linkProvider] == cookieFor(target.linkProvider)
            }
        }
        if (result.playlistId.isBlank()) return null
        val target = targets[result.playlistId] ?: throw AiSuggestionException("推荐的歌单无效，请重试")
        return PlaylistRecommendation(
            song, target, if (target.bound) providerLabel(target.linkProvider) else "本地",
            result.reason, cookies[target.linkProvider].orEmpty(),
        )
    }

    private suspend fun canRecommend(playlist: PlaylistEntity, cookie: String): Boolean {
        if (!playlist.bound) return playlist.linkProvider.isBlank() && playlist.linkId.isBlank()
        if (cookie.isBlank() || playlistWriteMode(playlist) != PlaylistWriteMode.Platform) return false
        return try {
            app.repository.playlistWritable(playlist.linkProvider, cookie, playlist.linkId) == true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    internal fun addRecommendation(target: PlaylistRecommendation): Deferred<PlaylistEditResult> = viewModelScope.async {
        playlistMutex.withLock {
            val id = target.playlist.id
            val cookie = app.settings.cookieSnapshot().cookies[target.playlist.linkProvider].orEmpty()
            val playlist = libraryDao.playlistOnce(id)
            if (playlist == null || !target.matches(playlist, cookie)) {
                return@withLock PlaylistEditResult(false, "账号、歌单或写入权限有变化，请重新推荐", true)
            }
            if (id in playlistsContaining(target.song).first()) {
                return@withLock PlaylistEditResult(false, "这首歌已经在歌单里")
            }
            val sink = EditSink()
            sink.result(addSongsLocked(id, listOf(target.song), sink, target))
        }
    }

    internal suspend fun setFavoriteSyncEnabled(enabled: Boolean) {
        app.settings.favoriteSyncEnabled(enabled)
    }

    fun addSongsToLibrary(name: String, songs: List<Song>) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val id = UUID.randomUUID().toString()
            libraryDao.putPlaylist(
                PlaylistEntity(id = id, name = name.trim().ifBlank { "未命名歌单" }, createdAt = now, updatedAt = now, dirty = true)
            )
            libraryDao.replaceEntries(
                id,
                songs.mapIndexed { index, song ->
                    PlaylistEntryEntity(id, index, song.key, json.encodeToString(song.forStorage()))
                },
            )
            app.sync.onLocalChange()
            message("已保存为「${name.trim().ifBlank { "未命名歌单" }}」")
        }
    }

    // ---------- 平台歌单绑定 ----------

    /** 自动刷新的节流间隔：打开详情页 / 进“我的”时最多每 15 分钟拉一次平台。 */
    private val boundRefreshIntervalMs = 15L * 60_000

    /**
     * 把平台歌单绑定为本地歌单：已绑定同一平台歌单的刷新内容；同名普通歌单原地升级（不产生重复行）；
     * 都没有就新建。绑定后本地内容跟随平台刷新。
     */
    fun bindPlatformPlaylist(name: String, provider: String, remoteId: String, cover: String, songs: List<Song>) {
        if (songs.isEmpty() || remoteId.isBlank()) return
        launchPlaylistEdit { bindPlatformPlaylistNow(name, provider, remoteId, cover, songs) }
    }

    /** [bindPlatformPlaylist] 的实现；批量导入时在同一个锁里连着调用，免得交错。 */
    private suspend fun bindPlatformPlaylistNow(
        name: String,
        provider: String,
        remoteId: String,
        cover: String,
        songs: List<Song>,
    ) {
        val now = System.currentTimeMillis()
        val trimmed = name.trim().ifBlank { "未命名歌单" }
        val target = bindingTarget(libraryDao.allPlaylistsOnce(), provider, remoteId, trimmed)
        if (target == null) {
            val id = UUID.randomUUID().toString()
            libraryDao.putPlaylist(
                PlaylistEntity(
                    id = id,
                    name = trimmed,
                    createdAt = now,
                    updatedAt = now,
                    dirty = true,
                    linkProvider = provider,
                    linkId = remoteId,
                    linkCover = cover,
                    linkSyncedAt = now,
                )
            )
            libraryDao.replaceEntries(
                id,
                songs.distinctBy { it.key }.mapIndexed { index, song ->
                    PlaylistEntryEntity(id, index, song.key, json.encodeToString(song.forStorage()))
                },
            )
            app.sync.onLocalChange()
            _boundAccess.update { it - id }
            message("已绑定「$trimmed」，平台更新会自动同步")
        } else {
            libraryDao.putPlaylist(
                target.copy(
                    linkProvider = provider,
                    linkId = remoteId,
                    linkCover = cover,
                    linkSyncedAt = now,
                )
            )
            libraryDao.replaceEntries(
                target.id,
                songs.distinctBy { it.key }.mapIndexed { index, song ->
                    PlaylistEntryEntity(target.id, index, song.key, json.encodeToString(song.forStorage()))
                },
            )
            libraryDao.markDirty(target.id, now)
            app.sync.onLocalChange()
            _boundAccess.update { it - target.id }
            message("已绑定「${target.name}」，共 ${songs.size} 首")
        }
    }

    // ---------- 登录后导入平台歌单 ----------

    /**
     * 登录成功（或粘贴了新的非空 Cookie）后拉一次这个平台的私人歌单，有还没绑定的就问要不要导入。
     *
     * 只在 Cookie 由空变非空时触发：[previousCookie] 为空才算登录；已经在用的账号、
     * 退出登录、同步推过来的 Cookie 都不弹；[promptPlatformImportEnabled] 为假的平台也不弹。
     */
    private fun maybePromptPlatformImport(providerId: String, previousCookie: String, cookie: String) {
        // 只在「从没登录过 → 登录上」时问：退出再登、换账号（Cookie 非空变非空）都不再弹，
        // 需要的话去平台账号页的 ⋮ 里手动打开
        if (previousCookie.isNotBlank() || cookie.isBlank()) return
        if (promptPlatformImportEnabled[providerId] == false) return
        viewModelScope.launch {
            val playlists = runCatching { app.repository.userPlaylists(providerId, cookie, 1, 100) }
                .getOrElse { error ->
                    if (error is CancellationException) throw error
                    return@launch
                }
                .filter { it.id.isNotBlank() && it.name.isNotBlank() }
            val marks = platformImportMarks(providerId, playlists, libraryDao.allPlaylistsOnce())
            // 没有歌单，或者全都绑过了（退出再登、绑定从别的设备同步过来）：没有可导入的，不打扰
            if (!marks.hasImportable(playlists)) return@launch
            _platformImport.value = PlatformImportUi(
                provider = providerId,
                providerName = providerName(providerId),
                playlists = playlists,
                boundIds = marks.boundIds,
                mergeableNames = marks.mergeableIds,
            )
        }
    }

    /** 平台账号页的「导入歌单…」：随时能再打开，不看「已问过」。 */
    fun openPlatformImport(providerId: String) {
        val cookie = cookieFor(providerId)
        if (cookie.isBlank()) {
            message("先登录${providerName(providerId)}")
            return
        }
        _platformImport.value = PlatformImportUi(
            provider = providerId,
            providerName = providerName(providerId),
            loading = true,
        )
        viewModelScope.launch {
            val playlists = runCatching { app.repository.userPlaylists(providerId, cookie, 1, 100) }
                .getOrElse { error ->
                    if (error is CancellationException) throw error
                    _platformImport.update { it.copy(loading = false, error = error.message ?: "平台没有响应") }
                    return@launch
                }
                .filter { it.id.isNotBlank() && it.name.isNotBlank() }
            val marks = platformImportMarks(providerId, playlists, libraryDao.allPlaylistsOnce())
            _platformImport.update {
                it.copy(
                    loading = false,
                    playlists = playlists,
                    boundIds = marks.boundIds,
                    mergeableNames = marks.mergeableIds,
                )
            }
        }
    }

    /** 关面板。[forever] 为真即「这个平台不再询问」，之后登录不再自动弹。 */
    /** 关面板。导入中关掉＝取消剩下的，已经写进去的照留（面板里先问过一句）。 */
    fun dismissPlatformImport(forever: Boolean = false) {
        val current = _platformImport.value
        platformImportJob?.cancel()
        platformImportJob = null
        _platformImport.value = PlatformImportUi()
        if (forever && current.provider.isNotBlank()) promptPlatformImportEnabled[current.provider] = false
    }

    /** 平台账号页里重新打开自动询问（只在本进程有效，见 [promptPlatformImportEnabled]）。 */
    fun resetPlatformImportPrompt(providerId: String) {
        promptPlatformImportEnabled[providerId] = true
        message("下次登录${providerName(providerId)}会再问一次是否导入歌单")
    }

    /** 把勾中的平台歌单导入成绑定歌单；每首按平台返回的顺序。 */
    fun applyPlatformImport(ids: List<String>) {
        val current = _platformImport.value
        if (current.provider.isBlank() || ids.isEmpty() || current.applying != null) return
        val selected = current.playlists.filter { it.id in ids }
        if (selected.isEmpty()) return
        _platformImport.update { it.copy(applying = 0 to selected.size) }
        platformImportJob = viewModelScope.launch {
            val provider = current.provider
            val cookie = cookieFor(provider)
            var imported = 0
            var songs = 0
            try {
                selected.forEachIndexed { index, playlist ->
                    _platformImport.update { it.copy(applying = index to selected.size) }
                    val content = runCatching { app.repository.playlistSongs(provider, cookie, playlist.id) }
                        .getOrElse { error ->
                            if (error is CancellationException) throw error
                            emptyList()
                        }
                    if (content.isNotEmpty()) {
                        playlistMutex.withLock {
                            bindPlatformPlaylistNow(
                                name = playlist.name.ifBlank { "未命名歌单" },
                                provider = provider,
                                remoteId = playlist.id,
                                cover = playlist.cover,
                                songs = content,
                            )
                        }
                        imported++
                        songs += content.size
                    }
                }
            } finally {
                // 半路关掉也要把已经写进去的算清楚；整条走完则关面板并记下「问过了」
                platformImportJob = null
                _platformImport.value = PlatformImportUi()
                if (imported > 0) message("已导入 $imported 个歌单 · $songs 首")
                if (imported == selected.size) promptPlatformImportEnabled[provider] = false
            }
        }
    }

    /**
     * 从平台刷新一个绑定歌单。[manual] 为 false 时按 [boundRefreshIntervalMs] 节流、失败静默
     * （下次打开会再试）；手动同步总是执行并给出结果提示。
     */
    fun refreshBoundPlaylist(id: String, manual: Boolean = false, force: Boolean = false) {
        launchPlaylistEdit {
            val playlist = libraryDao.playlistOnce(id) ?: return@launchPlaylistEdit
            if (playlist.deletedAt != null || !playlist.bound) {
                if (manual) message("这个歌单没有绑定平台歌单")
                return@launchPlaylistEdit
            }
            val now = System.currentTimeMillis()
            if (!manual && !force && now - playlist.linkSyncedAt < boundRefreshIntervalMs) return@launchPlaylistEdit
            // 有排序还没推给平台时不要用平台内容把本地顺序盖回去；手动同步先把排序推完
            if (manual) {
                if (!flushPendingReorder(id)) return@launchPlaylistEdit
            } else if (reorderJobs[id] != null) {
                return@launchPlaylistEdit
            }
            val songs = runCatching {
                app.repository.playlistSongs(playlist.linkProvider, cookieFor(playlist.linkProvider), playlist.linkId)
            }.getOrElse {
                if (it is CancellationException) throw it
                if (manual) message("同步失败：${it.message ?: "平台没有响应"}", error = true)
                return@launchPlaylistEdit
            }
            if (songs.isEmpty()) {
                if (manual) message("平台歌单暂时没有歌曲，本机内容保持不变")
                return@launchPlaylistEdit
            }
            // 拉平台要几秒：期间可能改了名、解除了绑定或删了歌单，重新读一次再写回，
            // 别把拉取前的那一整行盖回去（解除绑定会被写活、改名会被改回去）
            val latest = libraryDao.playlistOnce(id) ?: return@launchPlaylistEdit
            if (latest.deletedAt != null) return@launchPlaylistEdit
            // 拉取期间被解绑或换绑（包括同步带来的“另一台设备编辑过”）：不能再拿平台内容盖掉
            if (latest.linkProvider != playlist.linkProvider || latest.linkId != playlist.linkId) return@launchPlaylistEdit
            val entries = libraryDao.entriesOnce(id)
            val diff = boundDiff(entries.map { it.songKey }, songs.map { it.key })
            libraryDao.replaceEntries(
                id,
                songs.distinctBy { it.key }.mapIndexed { index, song ->
                    PlaylistEntryEntity(id, index, song.key, json.encodeToString(song.forStorage()))
                },
            )
            if (diff.changed) {
                libraryDao.putPlaylist(latest.copy(linkSyncedAt = now, updatedAt = now, dirty = true))
                app.sync.onLocalChange()
            } else {
                libraryDao.putPlaylist(latest.copy(linkSyncedAt = now))
            }
            if (manual || diff.changed) {
                val parts = buildList {
                    if (diff.added > 0) add("新增 ${diff.added} 首")
                    if (diff.removed > 0) add("移除 ${diff.removed} 首")
                }
                message(
                    if (parts.isEmpty()) "「${latest.name}」已同步，平台没有变化"
                    else "「${latest.name}」已同步：${parts.joinToString("，")}"
                )
            }
        }
    }

    /** 进“我的”时刷新所有到期的绑定歌单（每个按间隔节流，串行避免瞬时大量请求）。 */
    fun refreshStaleBoundPlaylists() {
        viewModelScope.launch {
            libraryDao.playlistsOnce()
                .filter { it.bound && System.currentTimeMillis() - it.linkSyncedAt >= boundRefreshIntervalMs }
                .forEach { refreshBoundPlaylist(it.id) }
        }
    }

    /** 解除绑定：保留当前内容，不再跟随平台更新。 */
    fun unbindPlaylist(id: String) {
        launchPlaylistEdit {
            val playlist = libraryDao.playlistOnce(id) ?: return@launchPlaylistEdit
            if (!playlist.bound) return@launchPlaylistEdit
            cancelPendingReorder(id)
            _boundAccess.update { it - id }
            // 绑定会同步：标成本机修改并推上去，其他设备也随之解绑
            libraryDao.putPlaylist(
                playlist.copy(
                    linkProvider = "",
                    linkId = "",
                    linkCover = "",
                    linkSyncedAt = 0L,
                    updatedAt = System.currentTimeMillis(),
                    dirty = true,
                )
            )
            app.sync.onLocalChange()
            message("已解除绑定，「${playlist.name}」保留当前歌曲，不再跟随平台更新")
        }
    }

    /** 绑定歌单的手动编辑和平台刷新会互相覆盖：编辑前先解除绑定，内容变成手动维护的副本。 */
    private suspend fun unbindIfBound(playlistId: String, report: EditReport = ::message) {
        val playlist = libraryDao.playlistOnce(playlistId) ?: return
        if (!playlist.bound) return
        // 接下来的编辑会推送；这里先把修改时间记上，解绑和编辑作为同一次修改同步出去
        libraryDao.putPlaylist(
            playlist.copy(
                linkProvider = "",
                linkId = "",
                linkCover = "",
                linkSyncedAt = 0L,
                updatedAt = System.currentTimeMillis(),
                dirty = true,
            )
        )
        report("已解除绑定，「${playlist.name}」改为手动维护，不再跟随平台更新", false)
    }

    fun playSavedSongs(records: List<SavedSong>) = viewModelScope.launch {
        if (records.isEmpty()) return@launch
        val songs = withContext(Dispatchers.Default) { records.map { it.song(json) } }
        songs.firstOrNull()?.let { play(it, songs) }
    }

    internal class FavoriteUndo(val saved: SavedSong, val removedAt: Long, val write: FavoriteSyncWrite?)

    private class FavoriteChange(val undo: FavoriteUndo?, val platformJob: Job?)

    private val favoriteMutex = Mutex()
    private val favoriteWrites = FavoriteWriteQueue(viewModelScope)
    private val aiClassifyJobs = ConcurrentHashMap<String, Job>()
    private val _aiClassifying = MutableStateFlow<Map<String, String>>(emptyMap())
    val aiClassifying = _aiClassifying.asStateFlow()

    fun toggleFavorite(song: Song) = viewModelScope.launch { changeFavorite(favoriteWriteSong(song)) }

    internal fun addFavorite(song: Song) = viewModelScope.launch { changeFavorite(favoriteWriteSong(song), selected = true) }

    internal fun removeFavorite(song: Song): Deferred<FavoriteUndo?> = viewModelScope.async {
        changeFavorite(favoriteWriteSong(song), selected = false)?.undo
    }

    /** 多选批量收藏：逐首按「收藏」写（已在收藏里的跳过），最后只提示一次。 */
    fun addFavorites(songs: List<Song>) = viewModelScope.launch {
        val targets = songs.map(::favoriteWriteSong).distinctBy { it.key }
        if (targets.isEmpty()) return@launch
        val added = targets.filter { song ->
            changeFavorite(song, selected = true, notifyUpload = false) != null
        }
        when {
            added.isEmpty() -> message("选中的歌都已在收藏里")
            else -> {
                val text = if (added.size == 1) "已加入收藏" else "已加入收藏 ${added.size} 首"
                uploadPrompt(text, added)?.let { _events.tryEmit(it) } ?: message(text)
            }
        }
    }

    /**
     * 播放时 current 可能已被换成实际取流源（例如网易云的歌用 QQ 播放）。
     * 收藏仍写回歌曲原本所属的平台；只有正在播放的这首歌才按主来源校正。
     */
    internal fun favoriteWriteSong(song: Song): Song =
        favoriteSourceSong(song, base.value.current, base.value.currentTrack?.primarySource?.song)

    internal fun undoFavorite(removal: Deferred<FavoriteUndo?>) = viewModelScope.launch {
        val undo = removal.await() ?: return@launch
        favoriteMutex.withLock {
            val dao = app.database.dao()
            val restored = app.database.withTransaction {
                val tombstone = dao.tombstone("favorite", undo.saved.key)
                if (tombstone?.deletedAt != undo.removedAt || dao.savedSong("favorite", undo.saved.key) != null) {
                    return@withTransaction false
                }
                dao.clearTombstone("favorite", undo.saved.key)
                dao.save(undo.saved)
                true
            }
            if (!restored) return@withLock
            app.sync.onLocalChange()
            runCatching { undo.saved.song(json) }.getOrNull()?.let { song ->
                enqueueFavoriteWrite(undo.write, song, add = true) { message(it, error = true) }
            }
        }
    }

    /** 助手只执行已确认的目标状态；不能把重复点击解释为反向切换。 */
    internal suspend fun applyFavoriteProposal(
        song: Song,
        add: Boolean,
        classify: Boolean = true,
        approved: (AiSettings) -> Boolean,
    ): Boolean = changeFavorite(song, selected = add, approved = approved, classify = classify) != null
    private suspend fun changeFavorite(
        song: Song,
        selected: Boolean? = null,
        approved: ((AiSettings) -> Boolean)? = null,
        classify: Boolean = true,
        notifyUpload: Boolean = true,
        reportFailure: (String) -> Unit = { message(it, error = true) },
    ): FavoriteChange? = favoriteMutex.withLock {
        val settings = app.settings.state.first()
        val dao = app.database.dao()
        val now = System.currentTimeMillis()
        // 直接查库也支持小组件的冷启动，并与跨设备收藏合并使用同一个事务边界。
        val (previous, add) = app.database.withTransaction {
            val saved = dao.savedSong("favorite", song.key)
            val desired = selected ?: (saved == null)
            if (desired == (saved != null)) return@withTransaction null
            if (desired) {
                dao.clearTombstone("favorite", song.key)
                remember("favorite", song)
            } else {
                dao.remove("favorite", song.key)
                dao.saveTombstone(SavedSongTombstone(song.key, "favorite", now))
            }
            saved to desired
        } ?: return@withLock null
        app.sync.onLocalChange()
        if (add && notifyUpload) uploadPrompt("已加入收藏", listOf(song))?.let { _events.tryEmit(it) }

        val target = previous?.let { runCatching { it.song(json) }.getOrNull() } ?: song
        val cookie = settings.cookies[target.source].orEmpty()
        val preference = settings.favoriteSync[target.source] ?: FavoriteSyncPreference()
        val write = if (settings.favoriteSyncEnabled) {
            FavoriteSyncWrite.forSong(
                target,
                NativeProviders.get(target.source),
                cookie,
                preference,
            )
        } else {
            null
        }
        val platformJob: Job? = if (add) {
            enqueueFavoriteWrite(write, target, true, reportFailure)
        } else {
            // 先停掉还在跑的自动分类，免得移出之后又被异步加回去
            aiClassifyJobs.remove(target.key)?.cancel()
            _aiClassifying.update { it - target.key }
            enqueueFavoriteWrite(write, target, false, reportFailure)
        }
        if (add && classify && favoriteClassificationAllowed(settings.favoriteSyncEnabled, preference)) {
            scheduleAiFavoriteClassify(
                song = target,
                settings = settings.ai,
                cookie = cookie,
                approved = approved,
                platformJob = platformJob,
                excludedPlaylistIds = favoriteClassificationExcluded(settings.favoriteSyncEnabled, preference, cookie),
            )
        }
        FavoriteChange(previous?.let { FavoriteUndo(it, now, write) }, platformJob)
    }

    /**
     * 收藏先落库，分类期间持续显示进度；分类失败也要明确告诉用户收藏已保留。
     *
     * 只处理歌曲来源平台自己支持的云歌单：本机音乐、自定义音源、未登录账号或平台没有
     * 个人歌单能力时直接结束，不创建任何本机/云端歌单。
     */
    private fun scheduleAiFavoriteClassify(
        song: Song,
        settings: AiSettings,
        cookie: String,
        approved: ((AiSettings) -> Boolean)?,
        platformJob: Job?,
        excludedPlaylistIds: Set<String> = emptySet(),
    ) {
        aiClassifyJobs.remove(song.key)?.cancel()
        _aiClassifying.update { it - song.key }
        if (!settings.enabled || !settings.autoClassifyOnFavorite) return
        // 分类模型被删除后设置页承诺暂停分类，不再反复提示失败
        if (settings.configId.isNotBlank() && app.harnessStore.settings.value.configs.none { it.id == settings.configId }) return
        if (!settings.configured) {
            _events.tryEmit(UiEvent.AiClassificationFailed(song.title))
            return
        }
        val provider = NativeProviders.get(song.source)?.takeIf { it.canChooseFavoritePlaylist() } ?: return
        if (cookie.isBlank()) return
        val job = viewModelScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            val startedAt = System.currentTimeMillis()
            try {
                // 收藏联动可能也在写平台，等它写完再分类，避免并发写同一张歌单
                platformJob?.join()
                val resolved = app.classificationSettings()
                if (approved != null && !approved(resolved)) return@launch
                val canWrite: suspend () -> Boolean = {
                    aiClassifyAccountIsCurrent(provider, cookie) &&
                        (approved == null || approved(resolved)) &&
                        app.classificationSettings() == resolved &&
                        app.database.dao().savedSong("favorite", song.key) != null
                }
                val classifier = AiCloudClassifier(
                    provider, cookie, resolved, excludedPlaylistIds = excludedPlaylistIds,
                )
                when (val result = classifier.classify(song, canWrite)) {
                    is AiCloudClassifyResult.Added -> _events.tryEmit(
                        UiEvent.AiClassified(
                            aiClassifiedText(result.playlist.name, song.source, providerName(song.source)),
                            { undoAiClassified(result.playlist.id, song, cookie) },
                        )
                    )
                    // 歌单里本来就有这首歌：没有写平台，也不能给“撤销”，否则会删掉原有条目
                    is AiCloudClassifyResult.AlreadyPresent -> message(
                        "「${song.title}」已在「${aiCloudPlaylistLabel(song.source, result.playlist.name)}」中"
                    )
                    AiCloudClassifyResult.NoMatch -> Unit
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (!isActive) return@launch
                AppLog.w("AiClassify", "classify failed: ${error.javaClass.simpleName}")
                _events.tryEmit(UiEvent.AiClassificationFailed(song.title))
            } finally {
                // 很快返回时也留一点时间让用户看见进度；取消收藏会取消这个后台等待。
                val remaining = 650L - (System.currentTimeMillis() - startedAt)
                if (isActive && remaining > 0) delay(remaining)
            }
        }
        aiClassifyJobs[song.key] = job
        _aiClassifying.update { it + (song.key to song.title) }
        job.invokeOnCompletion {
            // 回到收藏入口所在的主线程清理，旧任务结束不能抹掉同一首歌的新任务进度。
            viewModelScope.launch {
                if (aiClassifyJobs.remove(song.key, job)) _aiClassifying.update { it - song.key }
            }
        }
        job.start()
    }

    /** 撤销 AI 分类：只删本次实际新增的那一条；失败要明说，不能假装已经撤销。 */
    private fun undoAiClassified(playlistId: String, song: Song, cookie: String) = viewModelScope.launch {
        val provider = NativeProviders.get(song.source) ?: return@launch
        if (!aiClassifyAccountIsCurrent(provider, cookie)) {
            message("账号已变化，未撤销加歌", error = true)
            return@launch
        }
        try {
            undoAiCloudTrack(provider, cookie, playlistId, song)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            message("撤销失败：${favoriteFailureReason(error)}", error = true)
        }
    }

    private suspend fun aiClassifyAccountIsCurrent(
        provider: com.github.mytv.music.data.native.NativeProvider,
        cookie: String,
    ): Boolean =
        NativeProviders.get(provider.info.id) === provider &&
            app.settings.cookieSnapshot().cookies[provider.info.id].orEmpty() == cookie

    /** 提示里的「平台 · 歌单」；平台名没命中映射时只显示歌单名，不暴露内部 id。 */
    private fun aiCloudPlaylistLabel(source: String, playlistName: String): String {
        val platform = providerName(source)
        return if (platform.isNotBlank() && platform != source) "$platform · $playlistName" else playlistName
    }
    private fun enqueueFavoriteWrite(
        write: FavoriteSyncWrite?,
        song: Song,
        add: Boolean,
        reportFailure: (String) -> Unit,
    ): Job? {
        if (write == null) return null
        return favoriteWrites.enqueue(song.key) {
            val remoteId = try {
                write.apply(song, add) { favoriteAccountIsCurrent(write) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val localResult = if (add) "已在 App 收藏" else "已在 App 取消收藏"
                reportFailure("$localResult，${write.provider.info.name}同步失败：${favoriteFailureReason(error)}")
                return@enqueue
            }
            if (remoteId != null) updateFavoriteBoundPlaylists(write, remoteId, song, add)
        }
    }

    private suspend fun favoriteAccountIsCurrent(write: FavoriteSyncWrite): Boolean {
        val providerId = write.provider.info.id
        return app.settings.cookieSnapshot().cookies[providerId].orEmpty() == write.cookie &&
            NativeProviders.get(providerId) === write.provider
    }

    private suspend fun updateFavoriteBoundPlaylists(write: FavoriteSyncWrite, remoteId: String, song: Song, add: Boolean) {
        playlistMutex.withLock {
            if (!favoriteAccountIsCurrent(write)) return@withLock
            val copies = app.database.withTransaction {
                val matching = libraryDao.playlistsOnce().filter { it.linkProvider == song.source && it.linkId == remoteId }
                val now = System.currentTimeMillis()
                matching.forEach { playlist ->
                    val entries = libraryDao.entriesOnce(playlist.id)
                    if (add == entries.any { it.songKey == song.key }) return@forEach
                    // 平台已确认增删，直接更新本机副本，移除最后一首也能落库。
                    val updated = if (add) entries + entryOf(playlist.id, entries.size, song)
                    else entries.filterNot { it.songKey == song.key }.mapIndexed { index, entry -> entry.copy(position = index) }
                    libraryDao.replaceEntries(playlist.id, updated)
                    libraryDao.putPlaylist(playlist.copy(linkSyncedAt = now, updatedAt = now, dirty = true))
                }
                matching
            }
            if (copies.isNotEmpty()) app.sync.onLocalChange()
            copies.forEach { scheduleBoundReload(it.id) }
        }
    }

    /** 同一首歌同时只跑一次下载；重复点击只提示，不并发写同一个文件。 */
    private val downloading = mutableSetOf<String>()

    /** 边听边存这一轮进程里已经试过的歌：失败不重试、不写失败记录，也不刷提示。 */
    private val autoSaveAttempted = mutableSetOf<String>()

    fun download(song: Song) = viewModelScope.launch { startDownload(song, automatic = false) }

    /**
     * 边听边存：在线播放满一小段后自动存进「下载」。已下载、本地音乐、直播和试听片段跳过；
     * 失败时静默收回占位记录，不弹提示也不在下载页留下失败条目。
     */
    private fun maybeAutoSaveWhileListening(positionMs: Long, durationMs: Long) {
        if (!settingsState.value.saveWhileListening) return
        val song = base.value.current ?: return
        if (song.source == LOCAL_SOURCE || song.isLive || song.url.isBlank()) return
        // 在线播放清单（Apple 整曲、云听回听）不是音频文件，存下来也放不了
        val urlExtension = Uri.parse(song.url).path?.let { File(it).extension }.orEmpty()
        if (song.ext.lowercase(Locale.ROOT) in PLAYLIST_EXTENSIONS ||
            urlExtension.lowercase(Locale.ROOT) in PLAYLIST_EXTENSIONS
        ) return
        val key = song.key
        if (key in autoSaveAttempted || key in downloading) return
        val threshold = autoSaveThresholdMs(durationMs)
        if (positionMs < threshold) return
        if (downloads.value.any { it.key == key && it.state == DOWNLOAD_DONE }) return
        if (autoSaveAttempted.size > AUTO_SAVE_MEMORY) autoSaveAttempted.clear()
        autoSaveAttempted += key
        viewModelScope.launch { startDownload(song, automatic = true) }
    }

    private suspend fun startDownload(song: Song, automatic: Boolean) {
        if (song.source == LOCAL_SOURCE) {
            if (automatic) return
            // 云端副本只当在线歌放（可以进播放缓存），不另存一份到“下载”
            if (app.localLibrary.playableItem(song.id) != null) {
                message("「${song.title}」是本地音乐，文件已经在设备上")
            } else {
                message("「${song.title}」是另一台设备上的本地音乐，只能在线播放，不能下载")
            }
            return
        }
        if (!downloading.add(song.key)) {
            if (!automatic) message("「${song.title}」正在下载")
            return
        }
        try {
            downloadSong(song, automatic)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            if (!automatic) message(error.message?.takeIf { it.isNotBlank() } ?: "下载失败", error = true)
        } finally {
            downloading.remove(song.key)
        }
    }

    private suspend fun downloadSong(song: Song, automatic: Boolean = false) {
        val appContext = getApplication<Application>()
        val dao = app.database.dao()
        // 上一次已完成的结果：这次重下失败时还原，别把原来的记录和文件一起弄丢
        val previous = runCatching {
            dao.downloads().first().firstOrNull { it.key == song.key && it.state == DOWNLOAD_DONE }
        }.getOrNull()
        // 自动保存失败时安静退回：有旧下载就还原，没有就删掉「下载中」占位，不写失败记录
        suspend fun failDownload(text: String) {
            if (automatic) restoreDownload(song.key, previous) else markDownloadFailed(song, previous, text)
            if (!automatic) message(text, error = true)
        }
        val directory = appContext.getExternalFilesDir("music") ?: appContext.filesDir
        fun targetFile(extension: String) = File(
            directory,
            "${song.name}-${song.artist}[${song.source}].$extension"
                .replace(Regex("[\\\\/:*?\"<>|]"), "_"),
        )
        // 先落库再取流：汽水要整曲下载解密，跨源回退还要搜别的平台，第一次可能很慢。
        // 这期间下载页要能看到「正在下载」，而不是一片空白。已经下好过的保留原记录，
        // 重下期间和进程被杀时都不会把旧文件和记录一起顶掉。
        val keepExisting = previous != null && withContext(Dispatchers.IO) { File(previous.path).isFile }
        if (!keepExisting) {
            dao.saveDownload(
                DownloadRecord(
                    song.key,
                    json.encodeToString(song.copy(url = "")),
                    targetFile(song.ext.ifBlank { "mp3" }.lowercase()).absolutePath,
                    DOWNLOAD_ACTIVE,
                    System.currentTimeMillis(),
                )
            )
        }
        if (!automatic) message("开始下载「${song.title}」")

        var failure: Throwable? = null
        val resolved = runCatching { resolvePlayable(canonicalForSong(song), forDownload = true) }
            .onFailure {
                if (it is CancellationException) throw it
                failure = it
            }
            .getOrNull()
        val ready = resolved?.resolution as? Resolution.Ready
        if (resolved == null || ready == null || ready.url.isBlank()) {
            val text = resolved?.let { noSourceMessage(it.track, it.resolution) }
                ?.takeIf { it.isNotBlank() }
                ?: failure?.message?.takeIf { it.isNotBlank() }
                ?: "没有可下载的地址"
            failDownload(text)
            return
        }
        // 试听片段不是整曲，不能落成「已下载」（正常流程里 forDownload 已经排除了它，这里兜底）
        if (ready.isPreview) {
            failDownload("「${song.title}」当前账号只能试听，无法下载整曲")
            return
        }
        val url = try {
            if (ready.source.providerId.startsWith(com.github.mytv.music.data.subsonic.SUBSONIC_PROVIDER_PREFIX)) {
                app.repository.downloadUrl(ready.source.song, cookieFor(ready.source.providerId))
            } else {
                ready.url
            }
        } catch (error: Exception) {
            failDownload(error.message?.takeIf { it.isNotBlank() } ?: "没有可下载的地址")
            return
        }
        val subsonicDownload = ready.source.providerId.startsWith(com.github.mytv.music.data.subsonic.SUBSONIC_PROVIDER_PREFIX)
        // 只用这次取流拿到的真实后缀，不再拿搜索结果的元数据猜
        fun extensionOf(streamUrl: String) = listOf(
            ready.source.song.ext,
            if (subsonicDownload) com.github.mytv.music.data.native.extensionFromUrl(streamUrl)
            else Uri.parse(streamUrl).path?.let { File(it).extension }.orEmpty(),
        ).firstOrNull { it.isNotBlank() }?.lowercase() ?: "mp3"
        var streamUrl = url
        var file = targetFile(extensionOf(streamUrl))
        var temp = File(directory, "${file.name}.part")
        // 播放时实际用的那条地址。缓存按地址存，平台重新取流给的签名地址可能和它不一样，
        // 下载时先用这条去缓存里找才命得中。
        val playbackUrl = playbackStreamUrls[ready.source.song.key]
            ?.takeIf { it.startsWith("http", ignoreCase = true) }
        // 把这条地址落到临时文件；地址被 CDN 拒绝时抛 StreamRejected，交给调用方重新取流
        suspend fun fetchInto(target: File) = withContext(Dispatchers.IO) {
            target.delete()
            when {
                streamUrl.startsWith("file:") -> {
                    val cached = File(Uri.parse(streamUrl).path.orEmpty())
                    if (!cached.isFile) error("本地缓存文件不存在")
                    // 在线播放清单（Apple 整曲重写出来的 .m3u8）不是音频文件，存下来也放不了
                    if (cached.extension.lowercase(Locale.ROOT) in PLAYLIST_EXTENSIONS) {
                        error("这个音源只能在线播放，没有可下载的音频文件")
                    }
                    cached.copyTo(target, overwrite = true)
                }
                subsonicDownload -> {
                    val response = app.subsonic.openDownload(streamUrl) ?: error("服务器账号已变更，请重新下载")
                    response.use {
                        target.outputStream().use { output -> it.body.byteStream().copyTo(output) }
                    }
                }
                else -> {
                    // 和播放走同一套数据源：跨协议重定向、B 站防盗链、MHub 免证书、
                    // WebDAV/Subsonic 认证都在里面。以前这里自己发 OkHttp 请求，缺这些头
                    // 和路由，同一个地址播放器能放、下载却 403。
                    val source = app.streamDataSourceFactory.createDataSource()
                    try {
                        source.open(DataSpec(Uri.parse(streamUrl)))
                        target.outputStream().use { output ->
                            val buffer = ByteArray(COPY_BUFFER_BYTES)
                            while (true) {
                                val read = source.read(buffer, 0, buffer.size)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                            }
                        }
                    } catch (error: HttpDataSource.InvalidResponseCodeException) {
                        // 401/403/404/410 基本都是这条地址本身失效（签名地址过期、换过账号、
                        // CDN 换了节点），不是这首歌不能下：重新取一遍地址再试
                        if (error.responseCode in STREAM_RETRY_CODES) {
                            throw StreamRejected(error.responseCode, error.message.orEmpty())
                        }
                        throw error
                    } finally {
                        runCatching { source.close() }
                    }
                }
            }
            if (target.length() <= 0L) error("下载到的文件为空")
        }
        val size = try {
            withContext(Dispatchers.IO) {
                // 缓存直出用的暂存文件：命中后按缓存地址的真实后缀起名再改成正式文件
                val staged = File(directory, ".download-${song.key.hashCode()}.part")
                // 边听边存：播放器已经把整首读进播放缓存时直接拷出来，不再发一遍网络请求
                if (automatic && playbackUrl != null && extensionOf(playbackUrl) !in PLAYLIST_EXTENSIONS &&
                    copyCachedStream(playbackUrl, staged)
                ) {
                    streamUrl = playbackUrl
                    file = targetFile(extensionOf(playbackUrl))
                    if (!staged.renameTo(file)) {
                        staged.delete()
                        error("无法保存文件")
                    }
                    return@withContext file.length()
                }
                val networkError = runCatching {
                    try {
                        fetchInto(temp)
                    } catch (rejected: StreamRejected) {
                        // 清掉解析器和平台两侧的地址缓存再取一次：不清的话命中的还是被拒的那条
                        val fresh = runCatching {
                            resolver.invalidate(ready.source)
                            app.repository.invalidateStreamUrls(ready.source.providerId)
                            resolvePlayable(canonicalForSong(song), forDownload = true)
                        }.getOrNull()?.resolution as? Resolution.Ready
                        val freshUrl = fresh?.url?.takeIf { it.isNotBlank() && it != streamUrl }
                        if (freshUrl == null) {
                            error("下载失败：${rejected.code} ${rejected.message}，这首歌可能已下架或需要会员")
                        }
                        streamUrl = freshUrl
                        // 新地址的后缀可能和上一条不一样，文件名跟着换；上一个半成品文件别留着
                        temp.delete()
                        file = targetFile(extensionOf(freshUrl))
                        temp = File(directory, "${file.name}.part")
                        fetchInto(temp)
                    }
                }.exceptionOrNull()
                if (networkError is CancellationException) throw networkError
                if (networkError != null) {
                    // 地址被拒 / 网络断了，但播放器刚才已经把这首歌读进播放缓存：
                    // 缓存里有完整一份就直接拷出来，落成下载文件，不再发请求。
                    // 只有完整的一份才算数，半截的交给下面报错，不落成「已下载」。
                    temp.delete()
                    val cachedUrl = listOfNotNull(playbackUrl, streamUrl, url).distinct()
                        .firstOrNull { it.startsWith("http", ignoreCase = true) && copyCachedStream(it, staged) }
                        ?: throw networkError
                    streamUrl = cachedUrl
                    file = targetFile(extensionOf(cachedUrl))
                    if (!staged.renameTo(file)) error("无法保存文件")
                    return@withContext file.length()
                }
                // 先写临时文件再改名：重下失败也不会把上一次下好的同名文件截断
                if (!temp.renameTo(file)) error("无法保存文件")
                file.length()
            }
        } catch (cancel: CancellationException) {
            // 协程已取消，Room 的挂起函数会立刻再抛取消；恢复记录要用 NonCancellable
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) { temp.delete() }
                restoreDownload(song.key, previous)
            }
            throw cancel
        } catch (error: Exception) {
            withContext(Dispatchers.IO) { temp.delete() }
            val text = error.message?.takeIf { it.isNotBlank() } ?: "下载失败"
            failDownload(text)
            return
        }
        val stored = song.copy(url = "", ext = extensionOf(streamUrl), bitrate = ready.source.song.bitrate, size = size)
        dao.saveDownload(
            DownloadRecord(song.key, json.encodeToString(stored), file.absolutePath, DOWNLOAD_DONE, System.currentTimeMillis())
        )
        if (previous != null && previous.path != file.absolutePath) {
            withContext(Dispatchers.IO) {
                File(previous.path).delete()
                LocalLrc.writeSidecar(File(previous.path), "")
                DownloadCover.deleteSidecar(File(previous.path))
            }
        }
        if (!automatic) message("已下载「${song.title}」（${extensionOf(streamUrl).uppercase(Locale.ROOT)}）")
        // 歌词跟着一起存到音频旁边：断网时从本机文件放也能出词
        val lyric = try {
            downloadLyricFor(ready.source.song)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            ""
        }
        withContext(Dispatchers.IO) { LocalLrc.writeSidecar(file, lyric) }
        // 封面和歌词一样存在音频旁边：别的播放器按同名文件找得到；取不到就静默，下载本身已经成功
        DownloadCover.save(file, coverUrlAt(song.cover, COVER_DOWNLOAD_PX))
    }

    /**
     * 只从播放缓存里读出一整份写到 [target]：缓存里没有完整的一份就返回 false，不发网络请求。
     *
     * 用 CacheDataSource 而不是自己拼缓存分段：播放器按 Range 分段读，缓存里是好几块，
     * 只有它能跨块按序读出来；内容长度未知的流它也不认作「完整」，宁可退回网络。
     */
    private suspend fun copyCachedStream(url: String, target: File): Boolean = withContext(Dispatchers.IO) {
        val noNetwork = DataSource.Factory {
            object : DataSource {
                override fun addTransferListener(transferListener: TransferListener) = Unit
                override fun open(dataSpec: DataSpec): Long = throw IOException("播放缓存不完整")
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    throw IOException("播放缓存不完整")
                override fun getUri(): Uri? = null
                override fun close() = Unit
            }
        }
        val source = CacheDataSource.Factory()
            .setCache(app.mediaCache)
            .setUpstreamDataSourceFactory(noNetwork)
            .createDataSource()
        try {
            target.delete()
            source.open(DataSpec(Uri.parse(url)))
            target.outputStream().buffered().use { output ->
                val buffer = ByteArray(COPY_BUFFER_BYTES)
                while (true) {
                    val read = source.read(buffer, 0, buffer.size)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                }
            }
            target.length() > 0L
        } catch (_: Exception) {
            target.delete()
            false
        } finally {
            runCatching { source.close() }
        }
    }

    /** 下载时顺手取歌词；平台没有再用公共歌词兜底。取不到就留空，不影响下载结果。 */
    private suspend fun downloadLyricFor(song: Song): String {
        val fromProvider = try {
            app.repository.lyrics(song, cookieFor(song.source))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            ""
        }
        if (fromProvider.isNotBlank() || !settingsState.value.metadataFallback) return fromProvider
        return try {
            CommunityMetadata.fetch(song, needLyrics = true, needCover = false)?.lyrics.orEmpty()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            ""
        }
    }

    /** 下载失败留下一条可见的记录，下载页能提示原因并直接重试；上一次已经下好的保持原样。 */
    private suspend fun markDownloadFailed(song: Song, previous: DownloadRecord?, text: String) {
        if (previous != null && withContext(Dispatchers.IO) { File(previous.path).isFile }) {
            app.database.dao().saveDownload(previous)
            return
        }
        app.database.dao().saveDownload(
            DownloadRecord(
                song.key,
                json.encodeToString(song.copy(url = "")),
                "",
                DOWNLOAD_FAILED,
                System.currentTimeMillis(),
                text,
            )
        )
    }

    /** 下载没成时恢复上一次已完成的记录；没有旧记录就删掉「下载中」占位。 */
    private suspend fun restoreDownload(key: String, previous: DownloadRecord?) {
        if (previous != null && withContext(Dispatchers.IO) { File(previous.path).isFile }) {
            app.database.dao().saveDownload(previous)
        } else {
            app.database.dao().deleteDownload(key)
        }
    }

    /**
     * 单曲菜单「下载封面」：只给已经下好文件的歌补侧车封面。
     * 自动下载时也走 [DownloadCover.save]，取不到封面不影响歌曲本身。
     */
    fun saveCover(song: Song) = viewModelScope.launch {
        val saved = saveCoverToGallery(song.name, song.artist, song.cover)
        message(if (saved) "已保存「${song.title}」的封面到相册" else "没有取到「${song.title}」的封面", error = !saved)
    }

    fun saveCovers(songs: List<Song>) = saveCoverBatch(songs.map { Triple(it.name, it.artist, it.cover) })

    /** 搜索结果批量存封面：聚合结果不是 Song，直接按标题、歌手和封面地址取。 */
    fun saveTrackCovers(tracks: List<CanonicalTrack>) =
        saveCoverBatch(tracks.map { Triple(it.title, it.artists.joinToString("/"), it.cover) })

    /** 批量实现：没封面的跳过，每批 3 首并发，逐批报进度。 */
    private fun saveCoverBatch(targets: List<Triple<String, String, String>>) = viewModelScope.launch {
        val picked = targets.filter { it.third.isNotBlank() }.distinctBy { it.first to it.second }
        if (picked.isEmpty()) {
            message("选中的歌没有可存的封面", error = true)
            return@launch
        }
        val total = picked.size
        var saved = 0
        var done = 0
        message("正在保存封面 0/$total")
        picked.chunked(COVER_BATCH).forEach { chunk ->
            saved += chunk.map { (name, artist, cover) -> async(Dispatchers.IO) { saveCoverToGallery(name, artist, cover) } }
                .map { it.await() }
                .count { it }
            done = (done + chunk.size).coerceAtMost(total)
            message("正在保存封面 $done/$total")
        }
        message(if (saved > 0) "已保存 $saved 张封面到相册" else "没有取到封面", error = saved == 0)
    }

    /** 取封面原图写进相册；没地址、取不到或格式认不出都返回 false。 */
    private suspend fun saveCoverToGallery(name: String, artist: String, cover: String): Boolean {
        val bytes = DownloadCover.fetchBytes(coverUrlAt(cover, COVER_DOWNLOAD_PX)) ?: return false
        val extension = DownloadCover.extensionOf(bytes) ?: return false
        // 相册里按「歌名-歌手」命名，不带下载来源后缀
        val fileName = "$name-$artist.$extension".replace(Regex("[\\\\/:*?\"<>|]"), "_")
        return runCatching { DownloadExport.exportImage(getApplication(), fileName, bytes) }.isSuccess
    }

    fun deleteDownload(record: DownloadRecord) = viewModelScope.launch {
        if (record.path.isNotBlank()) {
            File(record.path).delete()
            LocalLrc.writeSidecar(File(record.path), "")
            DownloadCover.deleteSidecar(File(record.path))
        }
        app.database.dao().deleteDownload(record.key)
    }

    /** 把已下载的歌复制到公共 Download/myMusic（连同 .lrc），应用内那份留着继续离线播放。 */
    fun exportDownloads(records: List<DownloadRecord>) = viewModelScope.launch {
        val context = getApplication<Application>()
        if (Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            message("没有存储权限，无法导出到 Download", error = true)
            return@launch
        }
        val targets = records.filter { it.state == DOWNLOAD_DONE && it.path.isNotBlank() }
        if (targets.isEmpty()) {
            message("没有可导出的下载", error = true)
            return@launch
        }
        val failures = withContext(Dispatchers.IO) {
            targets.filter { runCatching { DownloadExport.export(context, File(it.path)) }.isFailure }
        }
        val exported = targets.size - failures.size
        when {
            exported == 0 -> message("导出失败，歌曲文件可能已被删除", error = true)
            failures.isNotEmpty() -> message("已导出 $exported 首，剩余 ${failures.size} 首失败", error = true)
            targets.size == 1 -> message("已导出「${targets.first().song(json).title}」到 Download/${DownloadExport.FOLDER}")
            else -> message("已导出 ${targets.size} 首到 Download/${DownloadExport.FOLDER}")
        }
    }

    fun playDownloaded(record: DownloadRecord) {
        val song = record.song(json)
        val file = File(record.path)
        if (!file.exists()) {
            message("本地文件已不存在", error = true)
            return
        }
        play(song.copy(url = Uri.fromFile(file).toString()), listOf(song))
    }

    /** 多选下载播放：按列表顺序排队，文件已不在的跳过。 */
    fun playDownloaded(records: List<DownloadRecord>) {
        val songs = records.mapNotNull { record ->
            val file = File(record.path)
            if (!file.exists() || file.length() <= 0L) null
            else record.song(json).copy(url = Uri.fromFile(file).toString())
        }
        if (songs.isEmpty()) {
            message("本地文件已不存在", error = true)
            return
        }
        if (songs.size < records.size) message("有 ${records.size - songs.size} 首的本地文件已不存在，已跳过")
        play(songs.first(), songs)
    }

    // ---------- playback ----------

    /** [openPlayer] 为 false 时只换队列开播，不弹出播放页（详情页海报视图）；平时按 [autoOpenPlayer]。 */
    fun play(
        song: Song,
        queue: List<Song> = listOf(song),
        openPlayer: Boolean = true,
        origin: PlaybackOrigin? = originForQueue(queue),
    ) {
        val (selected, ordered) = newQueue(song, queue)
        playTrack(selected, ordered, openPlayer = openPlayer, playbackOrigin = origin)
    }

    /** 当前详情页里的列表（含筛选后的子集）开播时，记住它属于哪张平台歌单。 */
    private fun originForQueue(queue: List<Song>): PlaybackOrigin? {
        val page = _collection.value
        if (page.key.isBlank() || queue.isEmpty() || page.songs.isEmpty()) return null
        val keys = page.songs.mapTo(HashSet()) { it.key }
        if (!queue.all { it.key in keys }) return null
        return PlaybackOrigin("collection", page.key, page.title)
    }

    /** 自建歌单详情开播；[queue] 可以是筛选后的结果，定位仍在完整歌单里找当前歌。 */
    fun playLocalPlaylist(song: Song, queue: List<Song>, playlistId: String, title: String, openPlayer: Boolean = true) =
        play(song, queue, openPlayer, PlaybackOrigin("local", playlistId, title))

    /** 和 [play] 一样，但等到装进播放器（或失败）才返回；组件后台起播用。[feed] 是这份队列所属的听歌模式。 */
    private suspend fun playNow(song: Song, queue: List<Song>, openPlayer: Boolean): Boolean {
        val generation = beginPlaybackStart()
        val (selected, ordered) = newQueue(song, queue)
        return startTrack(selected, ordered, null, openPlayer, generation = generation)
    }

    /** 取消尚未装入播放器的聚合起播；已经在播的队列等新队列成功装入才结束。 */
    private fun beginPlaybackStart(): Long {
        if (aggregateActiveFeed == null && aggregateFeedJob?.isActive == true) stopAggregateListen()
        return ++playbackStartGeneration
    }

    /**
     * 队列从点中的这首开始排：点第 5 首就 5、6、7……放完再绕回 1、2、3、4，别一上来就跳回第一首。
     */
    private fun newQueue(song: Song, queue: List<Song>): Pair<CanonicalTrack, List<CanonicalTrack>> {
        val selected = canonicalForSong(song)
        val tracks = queue.map { canonicalForSong(it) }.ifEmpty { listOf(selected) }
        val at = tracks.indexOfFirst { it.id == selected.id }
        val ordered = if (at < 0) {
            listOf(selected) + tracks.filter { it.id != selected.id }
        } else {
            (tracks.drop(at) + tracks.take(at)).distinctBy { it.id }
        }
        return selected to ordered
    }

    fun playTrack(
        track: CanonicalTrack,
        queue: List<CanonicalTrack> = listOf(track),
        pinnedProvider: String? = null,
        openPlayer: Boolean = true,
        playbackOrigin: PlaybackOrigin? = null,
    ) {
        val generation = beginPlaybackStart()
        viewModelScope.launch { startTrack(track, queue, pinnedProvider, openPlayer, playbackOrigin, generation = generation) }
    }

    /** 解析 [track] 并把整份队列装进播放器开播；装上了返回 true。 */
    private suspend fun startTrack(
        track: CanonicalTrack,
        queue: List<CanonicalTrack>,
        pinnedProvider: String?,
        openPlayer: Boolean,
        origin: PlaybackOrigin? = null,
        emptyQueueId: Int? = null,
        generation: Long,
        aggregate: AggregateActiveFeed? = null,
        listening: ActiveFeed? = null,
    ): Boolean {
        val player = awaitController()
        restoreJob?.await()
        currentCoroutineContext().ensureActive()
        if (generation != playbackStartGeneration) return false
        if (player == null) {
            base.value = base.value.copy(error = "播放器尚未就绪")
            return false
        }
        // 普通点播只看代次；队列恢复（emptyQueueId 非空）还要求原队列仍为空，避免盖掉解析期间的点歌或清空。
        fun canStart() = generation == playbackStartGeneration && (emptyQueueId == null || (
            controller === player && base.value.queueId == emptyQueueId &&
                base.value.queue.isEmpty() && player.mediaItemCount == 0
        ))
        if (!canStart() || !player.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS)) return false
        resetQualitySession()
        // 队列里已经有这首就照队列给的顺序放（newQueue 已把起点轮转过），从它的位置起播；不在就排到最前面
        val ordered = (if (queue.any { it.id == track.id }) queue else listOf(track) + queue).distinctBy { it.id }
        var startIndex = ordered.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        // 实际起播的那首：点中的这首全源失败时往后顺延，见下面的循环
        var target = track
        var local = localFileFor(target)
        var playableTrack = target
        var ready: Resolution.Ready? = null
        var startSkipNotice = ""
        var skipped = 0
        var firstFailure: Pair<String, String>? = null
        while (local == null) {
            // 用户点名的平台只对点中的这首有效，顺延到后面的歌按正常换源规则走
            val result = resolvePlayable(target, pinnedProvider.takeIf { target.id == track.id })
            // 不让解析较慢的旧点播覆盖后来选中的队列，或清空后重新起播。
            currentCoroutineContext().ensureActive()
            if (!canStart() || !player.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS)) return false
            playableTrack = result.track
            ready = result.resolution as? Resolution.Ready
            if (ready != null) break
            val reason = noSourceMessage(playableTrack, result.resolution)
            val (firstReason, firstLink) = firstFailure
                ?: (reason to (result.resolution as? Resolution.None)?.deepLink.orEmpty()).also { firstFailure = it }
            skipped++
            // 「播放全部」碰上第一首全源失败：和放到一半遇到放不了的歌一样，提示原因并从下一首起播，
            // 不能整份队列都不装、停在提示条上不动（#138）。只有这一首、或者连着
            // MAX_UNPLAYABLE_SKIPS 首都不行（多半是断网或账号问题）才停下，给「在平台打开」
            if (startIndex + 1 >= ordered.size || skipped >= MAX_UNPLAYABLE_SKIPS) {
                base.value = base.value.copy(
                    playbackNotice = if (skipped > 1) "连续 $skipped 首都没有可用音源：$firstReason" else firstReason,
                    deepLink = firstLink,
                )
                return false
            }
            AppLog.w("Player", "起播跳过《${target.title}》：$reason")
            if (startSkipNotice.isEmpty()) startSkipNotice = "已跳过《${target.title}》：$reason"
            startIndex++
            target = ordered[startIndex]
            playableTrack = target
            local = localFileFor(target)
        }
        val pinned = pinnedProvider.takeIf { target.id == track.id }
        if (pinned != null) pinnedProviders[playableTrack.id] = pinned
        val source = local?.first ?: ready!!.source
        // 聚合推荐起播时保留推荐来源元数据；本地文件替换只改播放地址。
        val resolvedSong = AggregateFeedMetadata.preserve(
            target.sources.first().song,
            source.song.copy(url = if (local != null) local.second else ready!!.url),
        )
        val canonicalQueue = ordered.map { if (it.id == target.id) playableTrack else it }
        val queueSongs = canonicalQueue.map { item ->
            if (item.id == playableTrack.id) resolvedSong else preferredSong(item)
        }
        val fallbackNotice = resolvedPlaybackNotice(
            skipped = startSkipNotice,
            isPreview = local == null && ready!!.isPreview,
            selectedSourceFallback = if (local == null && pinned != null && ready!!.source.providerId != pinned) {
                "所选平台不可用，已切换到${ready.source.providerName}"
            } else {
                null
            },
        )
        if (aggregate == null) stopAggregateListen()
        aggregateActiveFeed = aggregate
        aggregate?.let {
            it.playedTrackIds += playableTrack.id
            updateAggregateListen { ui -> ui.copy(active = true, starting = false, appending = true) }
        }
        activeFeed = listening
        _playlists.update { it.copy(listenActive = listening?.mode?.id.orEmpty()) }
        dormant = null
        // 上一份队列还在换源重试：它占着 failoverInProgress，新队列放不出来时的错误会被直接忽略
        failoverJob?.cancel()
        failoverJob = null
        failoverInProgress = false
        resolvedSources.clear()
        prefetchedNotices.clear()
        resolvedSources[playableTrack.id] = source
        AppLog.d(
            "Player",
            "起播《${resolvedSong.title}》${source.providerName}${if (local != null) "（本机文件）" else ""}" +
                "，队列 ${queueSongs.size} 首，从第 ${startIndex.coerceAtLeast(0) + 1} 首",
        )
        player.setMediaItems(queueSongs.map(::mediaItem), startIndex, 0)
        player.prepare()
        player.play()
        val requestId = base.value.queueId + 1
        base.value = base.value.copy(
            queue = queueSongs,
            canonicalQueue = canonicalQueue,
            queueId = requestId,
            playbackOrigin = origin,
            current = resolvedSong,
            currentTrack = playableTrack,
            currentSource = source,
            playerOpen = (openPlayer && autoOpenPlayer) || base.value.playerOpen,
            playbackNotice = fallbackNotice,
            error = "",
            deepLink = "",
        )
        verifyQueueApplied(player, requestId)
        rememberCanonical(playableTrack)
        // 起播的取流限时只约束播放器准备，历史写盘随后独立完成。
        if (aggregate == null) remember("history", historySong(resolvedSong))
        else viewModelScope.launch { remember("history", historySong(resolvedSong)) }
        if (origin?.kind == "local") viewModelScope.launch { app.settings.libraryPlaylistPlayed(origin.key) }
        loadLyrics(resolvedSong)
        return true
    }

    /**
     * MediaController 的命令要经会话转给播放器，会话正好在换播放器（交叉淡化换主）或刚重连时会被顶掉：
     * 界面已经换了歌，播放器却还是上一份队列，听感就是「点了没切」。装上以后核对一次，对不上补装一遍。
     */
    private fun verifyQueueApplied(player: MediaController, requestId: Int, retried: Boolean = false) {
        viewModelScope.launch {
            fun stillCurrent() = controller === player && base.value.queueId == requestId
            fun applied(): Boolean {
                val currentKey = base.value.current?.key ?: return true
                return player.mediaItemCount == base.value.queue.size && player.currentMediaItem?.mediaId == currentKey
            }
            delay(QUEUE_APPLY_CHECK_MS)
            if (!stillCurrent() || applied()) return@launch
            // 会话推送可能比命令慢一点：再等一会儿核对，别把正常的慢当成没装上
            delay(QUEUE_APPLY_RECHECK_MS)
            if (!stillCurrent() || applied()) return@launch
            val queue = base.value.queue
            val currentKey = base.value.current?.key ?: return@launch
            AppLog.w(
                "Player",
                "点歌没切过去：播放器在《${player.currentMediaItem?.mediaMetadata?.title}》（${player.mediaItemCount} 首），" +
                    "界面是《${base.value.current?.title}》（${queue.size} 首）" + if (retried) "，重装后仍不符" else "，重装队列",
            )
            if (retried) return@launch
            val index = queue.indexOfFirst { it.key == currentKey }.coerceAtLeast(0)
            player.setMediaItems(queue.map(::mediaItem), index, 0)
            player.prepare()
            player.play()
            verifyQueueApplied(player, requestId, retried = true)
        }
    }

    fun openQuality() {
        val state = base.value
        if (!state.canSwitchQuality) return
        val track = state.currentTrack ?: return
        val source = state.currentSource ?: return
        val song = state.current ?: return
        val player = controller ?: return
        val index = player.currentMediaItemIndex
        if (index !in state.queue.indices || player.currentMediaItem?.mediaId != song.key) return
        val sourceKey = CurrentQualityResolver.qualitySourceKey(source)
        val existing = state.qualityPicker
        val requested = effectiveAudioQuality()
        // 偏好可能在面板关着时改过；旧快照仍按旧偏好构建，复用会显示旧偏好并误判降档，必须重建
        if (existing.matches(state.queueId, song.key, sourceKey) &&
            existing.defaultOption?.requested == requested
        ) {
            base.value = base.value.copy(
                sourcePickerTrack = null,
                sourcePickerQueue = emptyList(),
                qualityPicker = existing.copy(open = true, index = index, error = ""),
            )
            if (!existing.resolved && !existing.loading) refreshQuality()
            return
        }
        resetQualitySession()
        val default = qualityResolver.defaultOption(source, song, requested, source.isPreview, state.decodedAudio)
        base.value = base.value.copy(
            sourcePickerTrack = null,
            sourcePickerQueue = emptyList(),
            qualityPicker = QualityPickerState(
                open = true,
                queueId = state.queueId,
                index = index,
                mediaId = song.key,
                sourceKey = sourceKey,
                track = track,
                source = source,
                defaultOption = default,
                options = listOf(default),
                currentId = default.id,
            ),
        )
        refreshQuality()
    }

    fun closeQuality() {
        qualityResolveJob?.cancel()
        base.update {
            it.copy(qualityPicker = it.qualityPicker.copy(open = false, loading = false, error = ""))
        }
    }

    fun refreshQuality() {
        val picker = base.value.qualityPicker
        val track = picker.track ?: return
        val source = picker.source ?: return
        val default = picker.defaultOption ?: return
        if (picker.switchingId.isNotBlank()) return
        qualityResolveJob?.cancel()
        val generation = picker.generation + 1
        base.update {
            it.copy(qualityPicker = it.qualityPicker.copy(open = true, loading = true, error = "", generation = generation))
        }
        qualityResolveJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val options = qualityResolver.resolve(
                    track,
                    source,
                    default,
                    settingsState.value.aggregation.allowPreview,
                )
                if (!qualitySnapshotValid(picker) || base.value.qualityPicker.generation != generation) return@launch
                base.update {
                    it.copy(qualityPicker = it.qualityPicker.copy(options = options, loading = false, resolved = true))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!qualitySnapshotValid(picker) || base.value.qualityPicker.generation != generation) return@launch
                base.update {
                    it.copy(qualityPicker = it.qualityPicker.copy(loading = false, resolved = true, error = "可用音质解析失败，请重试"))
                }
                AppLog.w("Quality", "当前曲音质解析失败《${track.title}》：${error.message}")
            }
        }
    }

    fun restoreDefaultQuality() {
        base.value.qualityPicker.defaultOption?.id?.let(::selectQuality)
    }

    fun selectQuality(optionId: String) {
        val picker = base.value.qualityPicker
        val track = picker.track ?: return
        val source = picker.source ?: return
        val target = picker.options.firstOrNull { it.id == optionId } ?: return
        val previous = picker.currentOption ?: return
        if (picker.switchingId.isNotBlank() || previous.id == target.id) return
        if (CrossfadeStatus.transition.value != null) {
            base.update { it.copy(qualityPicker = it.qualityPicker.copy(error = "切歌过渡结束后可切换音质")) }
            return
        }
        if (!qualitySnapshotValid(picker)) {
            resetQualitySession()
            return
        }
        qualityResolveJob?.cancel()
        base.update { it.copy(qualityPicker = it.qualityPicker.copy(loading = false, switchingId = target.id, error = "")) }
        qualitySwitchJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val prepared = if (target.isDefault && System.currentTimeMillis() - target.resolvedAt < QUALITY_URL_TTL_MS) {
                    target
                } else {
                    qualityResolver.prepare(track, source, target)
                }
                withContext(Dispatchers.Main) {
                    val player = controller
                    if (CrossfadeStatus.transition.value != null) {
                        base.update { it.copy(qualityPicker = it.qualityPicker.copy(switchingId = "", error = "切歌过渡结束后可切换音质")) }
                        return@withContext
                    }
                    if (player == null || !qualitySnapshotValid(picker) || base.value.qualityPicker.switchingId != target.id) {
                        if (!qualitySnapshotValid(picker)) resetQualitySession()
                        else base.update { it.copy(qualityPicker = it.qualityPicker.copy(switchingId = "")) }
                        return@withContext
                    }
                    val index = player.currentMediaItemIndex
                    if (index != picker.index || player.currentMediaItem?.mediaId != picker.mediaId) {
                        base.update { it.copy(qualityPicker = it.qualityPicker.copy(switchingId = "", error = "播放位置已经改变，请重新打开音质面板")) }
                        return@withContext
                    }
                    val position = player.currentPosition.coerceAtLeast(0L)
                    val resume = player.playWhenReady
                    val previousSong = base.value.queue.getOrNull(index) ?: base.value.current ?: return@withContext
                    val previousSource = base.value.currentSource ?: source
                    val targetSong = songForQuality(prepared)
                    val targetSource = source.copy(song = targetSong, isPreview = prepared.stream.preview, actualQuality = prepared.actual.id)
                    val pending = QualitySwitch(
                        player = player,
                        queueId = picker.queueId,
                        index = index,
                        mediaId = picker.mediaId,
                        sourceKey = picker.sourceKey,
                        previous = previous,
                        target = prepared.copy(song = targetSong),
                        previousSource = previousSource,
                        targetSource = targetSource,
                        previousSong = previousSong,
                        targetSong = targetSong,
                        positionMs = position,
                    )
                    qualitySwitchInFlight = pending
                    qualityReplacement = QualityReplacement(
                        pending.queueId, pending.index, pending.mediaId,
                        SystemClock.elapsedRealtime() + QUALITY_READY_TIMEOUT_MS,
                    )
                    AudioFormatStatus.publish(null)
                    base.update { it.copy(actualAudio = null) }
                    player.replaceMediaItem(index, mediaItem(targetSong))
                    player.seekTo(index, position)
                    player.playWhenReady = resume
                    if (player.playbackState == Player.STATE_IDLE) player.prepare()
                    awaitQualitySwitch(pending)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!qualitySnapshotValid(picker)) return@launch
                base.update {
                    it.copy(qualityPicker = it.qualityPicker.copy(switchingId = "", error = "${target.label}暂时不可用，仍播放${previous.label}"))
                }
                AppLog.w("Quality", "准备音质失败《${track.title}》${target.requested.id}：${error.message}")
            }
        }
    }

    private fun songForQuality(option: ResolvedStreamOption): Song {
        val stream = option.stream
        return option.song.copy(
            url = stream.url,
            ext = stream.ext.ifBlank { option.song.ext },
            bitrate = stream.bitrate.takeIf { it > 0 } ?: option.song.bitrate,
            extra = option.song.extra + stream.extra,
        )
    }

    private fun qualitySnapshotValid(picker: QualityPickerState): Boolean {
        val state = base.value
        val source = state.currentSource ?: return false
        return state.queueId == picker.queueId && state.current?.key == picker.mediaId &&
            state.queue.getOrNull(picker.index)?.key == picker.mediaId &&
            CurrentQualityResolver.qualitySourceKey(source) == picker.sourceKey
    }

    private suspend fun awaitQualitySwitch(pending: QualitySwitch) {
        val deadline = SystemClock.elapsedRealtime() + QUALITY_READY_TIMEOUT_MS
        while (qualitySwitchInFlight === pending && !pending.rollingBack) {
            currentCoroutineContext().ensureActive()
            val player = controller
            if (player !== pending.player || base.value.queueId != pending.queueId ||
                player?.currentMediaItemIndex != pending.index || player.currentMediaItem?.mediaId != pending.mediaId
            ) {
                if (qualitySwitchInFlight === pending) resetQualitySession()
                return
            }
            val actualUri = player.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
            if (qualityReplacement == null && player.playbackState == Player.STATE_READY &&
                (actualUri.isBlank() || actualUri == pending.targetSong.url)
            ) {
                completeQualitySwitch(pending)
                return
            }
            if (SystemClock.elapsedRealtime() >= deadline) {
                requestQualityRollback(pending, "新地址加载超时")
                return
            }
            delay(100)
        }
    }

    private fun completeQualitySwitch(pending: QualitySwitch) {
        if (qualitySwitchInFlight !== pending) return
        qualitySwitchInFlight = null
        base.value.currentTrack?.let { resolvedSources[it.id] = pending.targetSource }
        val resume = pending.player.playWhenReady
        base.update { state ->
            if (state.queueId != pending.queueId || state.queue.getOrNull(pending.index)?.key != pending.mediaId) return@update state
            val options = state.qualityPicker.options.map { option ->
                if (option.id == pending.target.id) pending.target else option
            }
            state.copy(
                queue = state.queue.mapIndexed { index, song -> if (index == pending.index) pending.targetSong else song },
                current = pending.targetSong,
                currentSource = pending.targetSource,
                playbackNotice = if (resume) {
                    "已切换到${pending.target.label}，从 ${formatPosition(pending.positionMs)} 继续"
                } else {
                    "已切换到${pending.target.label}，保持暂停"
                },
                qualityPicker = state.qualityPicker.copy(
                    open = false,
                    options = options,
                    currentId = pending.target.id,
                    switchingId = "",
                    error = "",
                ),
            )
        }
    }

    /** 主动切档的错误只回到旧地址，不能进入原有的跨平台 failover。 */
    private fun handleQualityPlaybackError(): Boolean {
        val pending = qualitySwitchInFlight ?: return false
        if (pending.rollingBack) {
            failQualityRollback(pending, "原地址也未能恢复")
        } else {
            requestQualityRollback(pending, "新地址无法播放")
        }
        return true
    }

    private fun requestQualityRollback(pending: QualitySwitch, reason: String) {
        if (qualitySwitchInFlight !== pending) return
        if (pending.rollingBack) {
            failQualityRollback(pending, reason)
            return
        }
        pending.rollingBack = true
        qualitySwitchJob = viewModelScope.launch(Dispatchers.Main) {
            val player = pending.player
            if (controller !== player || base.value.queueId != pending.queueId ||
                player.currentMediaItemIndex != pending.index || player.currentMediaItem?.mediaId != pending.mediaId
            ) {
                if (qualitySwitchInFlight === pending) resetQualitySession()
                return@launch
            }
            val resume = player.playWhenReady
            AudioFormatStatus.publish(null)
            qualityReplacement = QualityReplacement(
                pending.queueId, pending.index, pending.mediaId,
                SystemClock.elapsedRealtime() + QUALITY_READY_TIMEOUT_MS,
            )
            player.replaceMediaItem(pending.index, mediaItem(pending.previousSong))
            player.seekTo(pending.index, pending.positionMs)
            player.playWhenReady = resume
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            val deadline = SystemClock.elapsedRealtime() + QUALITY_READY_TIMEOUT_MS
            while (qualitySwitchInFlight === pending && pending.rollingBack) {
                currentCoroutineContext().ensureActive()
                val actualUri = player.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                if (qualityReplacement == null && player.playbackState == Player.STATE_READY &&
                    (actualUri.isBlank() || actualUri == pending.previousSong.url)
                ) {
                    qualitySwitchInFlight = null
                    base.value.currentTrack?.let { resolvedSources[it.id] = pending.previousSource }
                    base.update { state ->
                        state.copy(
                            queue = state.queue.mapIndexed { index, song -> if (index == pending.index) pending.previousSong else song },
                            current = pending.previousSong,
                            currentSource = pending.previousSource,
                            playbackNotice = "${pending.target.label}切换失败，已恢复${pending.previous.label}",
                            qualityPicker = state.qualityPicker.copy(
                                currentId = pending.previous.id,
                                switchingId = "",
                                error = "$reason，已恢复${pending.previous.label}",
                            ),
                        )
                    }
                    return@launch
                }
                if (SystemClock.elapsedRealtime() >= deadline) {
                    failQualityRollback(pending, "原地址恢复超时")
                    return@launch
                }
                delay(100)
            }
        }
    }

    private fun failQualityRollback(pending: QualitySwitch, reason: String) {
        if (qualitySwitchInFlight !== pending) return
        qualitySwitchInFlight = null
        pending.player.pause()
        base.value.currentTrack?.let { resolvedSources[it.id] = pending.previousSource }
        base.update { state ->
            state.copy(
                queue = state.queue.mapIndexed { index, song -> if (index == pending.index) pending.previousSong else song },
                current = pending.previousSong,
                currentSource = pending.previousSource,
                playbackNotice = "音质切换失败，已暂停",
                qualityPicker = state.qualityPicker.copy(
                    currentId = pending.previous.id,
                    switchingId = "",
                    error = "$reason。请重新解析当前音源",
                ),
            )
        }
    }

    private fun resetQualitySession() {
        qualityResolveJob?.cancel()
        qualitySwitchJob?.cancel()
        qualityResolveJob = null
        qualitySwitchJob = null
        qualityReplacement = null
        qualitySwitchInFlight = null
        if (base.value.qualityPicker.mediaId.isNotBlank() || base.value.qualityPicker.open) {
            base.update { it.copy(qualityPicker = QualityPickerState()) }
        }
    }

    fun openSource(track: CanonicalTrack, queue: List<CanonicalTrack> = _search.value.aggregateGroups) {
        if (base.value.qualityPicker.open) closeQuality()
        val ordered = queue.ifEmpty { listOf(track) }.let { list ->
            if (list.any { it.id == track.id }) list else listOf(track) + list
        }
        base.value = base.value.copy(
            sourcePickerTrack = track,
            sourcePickerQueue = ordered,
            sourcePickerBusy = "",
            sourcePickerError = "",
            sourcePickerInfo = "",
        )
    }

    fun openSourceForSong(song: Song, queue: List<Song>) {
        val track = canonicalForSong(song)
        val tracks = queue.map { canonicalForSong(it) }.ifEmpty { listOf(track) }
        openSource(track, tracks)
    }

    fun closeSource() {
        base.value = base.value.copy(
            sourcePickerTrack = null,
            sourcePickerQueue = emptyList(),
            sourcePickerBusy = "",
            sourcePickerError = "",
            sourcePickerInfo = "",
        )
    }

    fun chooseSource(providerId: String, remember: Boolean = false) {
        val track = base.value.sourcePickerTrack ?: return
        val queue = base.value.sourcePickerQueue.ifEmpty { listOf(track) }
        viewModelScope.launch {
            base.value = base.value.copy(sourcePickerBusy = providerId, sourcePickerError = "", sourcePickerInfo = "")
            if (providerId == LxPlatform.PROVIDER_ID) {
                if (remember) {
                    app.settings.saveAggregation(
                        settingsState.value.aggregation.copy(
                            playbackMode = PlaybackMode.Pinned,
                            pinnedProvider = providerId,
                        ),
                    )
                }
                pinnedProviders[track.id] = providerId
                base.value = base.value.copy(sourcePickerTrack = null, sourcePickerQueue = emptyList(), sourcePickerBusy = "")
                playTrack(track, queue, providerId)
                return@launch
            }
            val existing = track.sources.find { it.providerId == providerId }
            val source = if (existing != null) {
                existing
            } else {
                val originalSong = track.sources.firstOrNull()?.song
                if (originalSong == null) {
                    base.value = base.value.copy(sourcePickerBusy = "", sourcePickerError = "没有可匹配的原始曲目")
                    return@launch
                }
                val result = matchJob.matchOne(originalSong, providerId)
                if (!result.matched || result.song == null) {
                    base.value = base.value.copy(
                        sourcePickerBusy = "",
                        sourcePickerError = result.reason.ifBlank { "未找到同一版本" },
                    )
                    return@launch
                }
                TrackSource(
                    providerId = providerId,
                    providerName = providerName(providerId),
                    song = result.song,
                    matchScore = result.score,
                    matchMethod = result.method,
                )
            }
            val updated = if (existing != null) track else TrackMatcher.withSource(track, source)
            if (remember) {
                app.settings.saveAggregation(
                    settingsState.value.aggregation.copy(
                        playbackMode = PlaybackMode.Pinned,
                        pinnedProvider = providerId,
                    )
                )
            }
            pinnedProviders[updated.id] = providerId
            base.value = base.value.copy(
                sourcePickerTrack = null,
                sourcePickerQueue = emptyList(),
                sourcePickerBusy = "",
            )
            playTrack(updated, queue.map { if (it.id == updated.id) updated else it }, providerId)
        }
    }

    fun playAlternative(track: CanonicalTrack, source: TrackSource) {
        val single = TrackMatcher.singleSource(
            source.song,
            source.providerName,
            source.providerId,
            cookieFor(source.providerId),
        )
        pinnedProviders[single.id] = source.providerId
        base.value = base.value.copy(sourcePickerTrack = null, sourcePickerQueue = emptyList(), sourcePickerError = "")
        playTrack(single, listOf(single), source.providerId)
    }

    fun splitSource(track: CanonicalTrack, source: TrackSource) {
        viewModelScope.launch {
            val key = "${source.song.key}|${track.id}"
            splitOverrideKeys = splitOverrideKeys + key
            mergeTargets = mergeTargets - source.song.key
            searchEngine.clearCache()
            runCatching {
                aggregateDao.saveOverride(
                    TrackOverrideEntity(
                        sourceKey = source.song.key,
                        canonicalId = track.id,
                        action = "split",
                        updatedAt = System.currentTimeMillis(),
                    )
                )
            }
            val remaining = track.copy(
                sources = track.sources.filterNot { it.song.key == source.song.key },
                updatedAt = System.currentTimeMillis(),
            )
            val separatedRaw = TrackMatcher.singleSource(
                source.song,
                source.providerName,
                source.providerId,
                cookieFor(source.providerId),
            )
            val separated = if (remaining.sources.isNotEmpty() && separatedRaw.id == track.id) {
                separatedRaw.copy(id = "${separatedRaw.id}-split-${source.song.key.hashCode()}")
            } else {
                separatedRaw
            }
            val groups = _search.value.aggregateGroups.flatMap { group ->
                when {
                    group.id != track.id -> listOf(group)
                    remaining.sources.isEmpty() -> listOf(separated)
                    else -> listOf(remaining, separated)
                }
            }.distinctBy { it.id }
            _search.update { it.copy(aggregateGroups = groups) }
            base.value = base.value.copy(
                sourcePickerTrack = remaining.sources.takeIf { it.isNotEmpty() }?.let { remaining },
                sourcePickerInfo = if (remaining.sources.isEmpty()) "" else "已拆分，当前分组还剩 ${remaining.sources.size} 个来源",
                sourcePickerError = "",
                playbackNotice = "已将该来源拆分为独立版本",
            )
        }
    }

    fun openMerge(track: CanonicalTrack) {
        base.value = base.value.copy(mergeTrack = track)
    }

    fun closeMerge() {
        base.value = base.value.copy(mergeTrack = null)
    }

    fun mergeTo(target: CanonicalTrack) {
        val source = base.value.mergeTrack ?: return
        if (source.id == target.id) {
            closeMerge()
            return
        }
        val targetKey = target.sources.firstOrNull()?.song?.key ?: return
        viewModelScope.launch {
            source.sources.forEach { item ->
                mergeTargets = mergeTargets + (item.song.key to targetKey)
                splitOverrideKeys = splitOverrideKeys.filterNot { it.startsWith("${item.song.key}|") }.toSet()
                runCatching {
                    aggregateDao.saveOverride(
                        TrackOverrideEntity(
                            sourceKey = item.song.key,
                            canonicalId = "src:$targetKey",
                            action = "merge",
                            updatedAt = System.currentTimeMillis(),
                        )
                    )
                }
            }
            searchEngine.clearCache()
            val merged = source.sources.fold(target) { acc, item -> TrackMatcher.withSource(acc, item) }
                .copy(alternatives = (target.alternatives + source.alternatives).distinctBy { it.song.key })
            val groups = _search.value.aggregateGroups
                .filterNot { it.id == source.id }
                .map { if (it.id == target.id) merged else it }
            _search.update { it.copy(aggregateGroups = groups) }
            base.value = base.value.copy(
                mergeTrack = null,
                sourcePickerTrack = when (base.value.sourcePickerTrack?.id) {
                    source.id, target.id -> merged
                    else -> base.value.sourcePickerTrack
                },
                playbackNotice = "已合并到「${target.title}」",
            )
        }
    }

    fun mergeAlternative(track: CanonicalTrack, source: TrackSource) {
        val targetKey = track.sources.firstOrNull()?.song?.key ?: return
        viewModelScope.launch {
            mergeTargets = mergeTargets + (source.song.key to targetKey)
            splitOverrideKeys = splitOverrideKeys.filterNot { it.startsWith("${source.song.key}|") }.toSet()
            searchEngine.clearCache()
            runCatching {
                aggregateDao.saveOverride(
                    TrackOverrideEntity(
                        sourceKey = source.song.key,
                        canonicalId = "src:$targetKey",
                        action = "merge",
                        updatedAt = System.currentTimeMillis(),
                    )
                )
            }
            val updated = TrackMatcher.withSource(track, source).copy(
                alternatives = track.alternatives.filterNot { it.song.key == source.song.key },
            )
            _search.update { state ->
                state.copy(aggregateGroups = state.aggregateGroups.map { if (it.id == track.id) updated else it })
            }
            base.value = base.value.copy(
                sourcePickerTrack = if (base.value.sourcePickerTrack?.id == track.id) updated else base.value.sourcePickerTrack,
                sourcePickerInfo = "已合并到当前曲目",
                sourcePickerError = "",
            )
        }
    }

    fun clearOverrides() {
        splitOverrideKeys = emptySet()
        mergeTargets = emptyMap()
        searchEngine.clearCache()
        viewModelScope.launch(Dispatchers.IO) { runCatching { aggregateDao.clearOverrides() } }
        message("已恢复自动匹配")
    }

    /** ≥1200dp 平板右侧常驻播放窗格，开始播放时不必再弹出全屏播放页。 */
    private var autoOpenPlayer = true

    fun setAutoOpenPlayer(enabled: Boolean) {
        autoOpenPlayer = enabled
    }

    /** 播放页可以盖在海报墙上：打开、关掉播放页都不动 posterOpen，关掉后回到墙。 */
    fun openPlayer(open: Boolean) {
        base.value = base.value.copy(playerOpen = open)
    }

    /** 打开队列海报墙；从播放页进来时把播放页收起，露出墙。队列是空的就不开。 */
    fun openPosterWall() {
        if (base.value.queue.isEmpty()) return
        base.value = base.value.copy(posterOpen = true, playerOpen = false)
    }

    fun closePosterWall() {
        base.value = base.value.copy(posterOpen = false)
    }

    /** 点按迷你播放器（及平板播放条、正在播放面板、电视导航栏的正在播放）：按设置打开播放页或海报墙。 */
    fun openNowPlaying() {
        when (settingsState.value.miniPlayerTarget) {
            MiniPlayerTarget.Player -> openPlayer(true)
            MiniPlayerTarget.PosterWall -> openPosterWall()
        }
    }

    /** 迷你播放器右滑到底：回到当前队列所属歌单，并让详情页滚到正在播放的歌。 */
    fun openPlaybackOrigin() {
        val state = base.value
        val origin = state.playbackOrigin
        val song = state.current
        if (origin == null || origin.key.isBlank() || song == null) {
            message("当前队列不是从歌单开播的")
            return
        }
        base.value = state.copy(
            playerOpen = false,
            posterOpen = false,
            locateSongKey = song.key,
            locateRequestId = state.locateRequestId + 1,
        )
        when (origin.kind) {
            "collection" -> {
                activateCollection(origin.key)
                _events.tryEmit(UiEvent.OpenCollection(origin.title, origin.key))
            }
            "local" -> _events.tryEmit(UiEvent.OpenLocalPlaylist(origin.key))
            else -> message("找不到这张歌单")
        }
    }

    fun consumePlaybackLocate() {
        if (base.value.locateSongKey.isNotEmpty()) base.value = base.value.copy(locateSongKey = "")
    }

    fun clearError() {
        base.value = base.value.copy(error = "")
    }

    fun clearNotice() {
        base.value = base.value.copy(playbackNotice = "", deepLink = "")
    }

    // ---------- 听歌识曲 ----------

    fun startRecognition() {
        if (recognitionJob?.isActive == true) return
        recognitionJob = viewModelScope.launch {
            _recognition.value = RecognitionUiState(
                phase = RecognitionPhase.Listening,
                secondsLeft = MicRecorder.DEFAULT_SECONDS,
            )
            // 麦克风录音时先暂停，避免把自己的外放录进去；录完立即恢复
            val wasPlaying = controller?.isPlaying == true
            if (wasPlaying) controller?.pause()
            val recorded = try {
                MicRecorder.record(MicRecorder.DEFAULT_SECONDS) { progress, level ->
                    _recognition.update {
                        it.copy(
                            progress = progress,
                            level = level,
                            secondsLeft = ((1f - progress) * MicRecorder.DEFAULT_SECONDS).toInt().coerceAtLeast(0),
                        )
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                _recognition.value = recognitionError(error.message ?: "录音失败")
                return@launch
            } finally {
                if (wasPlaying) controller?.play()
            }
            if (!isActive) return@launch

            _recognition.value = RecognitionUiState(phase = RecognitionPhase.Matching)
            val matches = try {
                matchRecorded(recorded)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                _recognition.value = recognitionError(error.message ?: "识别失败")
                return@launch
            }
            _recognition.value = if (matches.isEmpty()) {
                recognitionError("没有识别到歌曲，请靠近音源再试")
            } else {
                RecognitionUiState(phase = RecognitionPhase.Done, results = matches)
            }
        }
    }

    fun dismissRecognition() {
        recognitionJob?.cancel()
        recognitionJob = null
        _recognition.value = RecognitionUiState()
    }

    private fun recognitionError(message: String) = RecognitionUiState(
        phase = RecognitionPhase.Error,
        message = message.ifBlank { "识别失败，请稍后重试" },
    )

    /** 网易云吃 3 秒指纹，酷狗吃整段 PCM；两个请求并行，结果按来源轮流合并。 */
    private suspend fun matchRecorded(recorded: RecordedAudio): List<Song> {
        val samples = withContext(Dispatchers.Default) { AudioResampler.toMono8k(recorded) }
        if (samples.isEmpty()) return emptyList()
        val neteasePcm = samples.copyOfRange(0, minOf(samples.size, MicRecorder.TARGET_RATE * 3))
        val fingerprint = ignoreFailure {
            withContext(Dispatchers.Main) { neteaseFingerprinter.fingerprint(neteasePcm) }
        }
        val kugouPcm = withContext(Dispatchers.Default) { AudioResampler.toPcm16(samples) }
        val cookie = settingsState.value.cookies["kugou"].orEmpty()
        return coroutineScope {
            val netease = async(Dispatchers.IO) {
                if (fingerprint == null || neteaseMatcher == null) {
                    emptyList()
                } else {
                    ignoreFailure { neteaseMatcher.matchAudio(fingerprint) }.orEmpty()
                }
            }
            val kugou = async(Dispatchers.IO) {
                if (kugouMatcher == null) {
                    emptyList()
                } else {
                    ignoreFailure { kugouMatcher.matchAudio(cookie, kugouPcm) }.orEmpty()
                }
            }
            RecognitionMerger.merge(netease.await().take(3), kugou.await().take(5))
        }
    }

    private suspend fun <T> ignoreFailure(block: suspend () -> T): T? =
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            null
        }

    fun transport(action: String) {
        val sleeping = dormant
        if (sleeping != null && (controller?.mediaItemCount ?: 0) == 0) {
            // 从磁盘接上的队列还没装进播放器：播放、切歌都先解析这一首再装
            when (action) {
                "play" -> watchResume(launchResume())
                "next", "previous" -> {
                    val forward = action == "next"
                    val target = dormantTargetIndex(sleeping.index, sleeping.songs.size, forward, base.value.repeat)
                    if (target != null) {
                        watchResume(launchResume(target, 0L))
                    } else {
                        base.update { it.copy(playbackNotice = if (forward) "已经是最后一首" else "已经是第一首") }
                    }
                }
                else -> toggleMode(controller, action)
            }
            return
        }
        val player = controller
        if (player == null) {
            // 队列还在、控制器却没了（比如服务刚被回收）：同样接着恢复，别静默不动
            if (base.value.queue.isNotEmpty()) {
                watchResume(launchResume())
            } else {
                base.update { it.copy(playbackNotice = "队列还是空的，先挑一首歌播放") }
            }
            return
        }
        when (action) {
            "play" -> if (player.isPlaying) player.pause() else player.play()
            "next" -> {
                // 上报要知道上一首是被「下一首」切走的，不是自己播完的
                base.value.current?.let { PlayReportHub.userAction(it.source, PlayEndReason.Next) }
                if (!navigate(player, forward = true)) {
                    base.update { it.copy(playbackNotice = "已经是最后一首") }
                }
            }
            "previous" -> {
                base.value.current?.let { PlayReportHub.userAction(it.source, PlayEndReason.Previous) }
                if (!navigate(player, forward = false)) {
                    base.update { it.copy(playbackNotice = "已经是第一首") }
                }
            }
            else -> toggleMode(player, action)
        }
    }

    /** 下一首 / 上一首：到队列头尾且开了循环就回绕；没歌、或到边界又不循环时返回 false，界面据此给提示。 */
    private fun navigate(player: MediaController, forward: Boolean): Boolean {
        if (player.mediaItemCount == 0) return false
        val target = if (forward) player.nextMediaItemIndex else player.previousMediaItemIndex
        if (target != C.INDEX_UNSET) {
            if (forward) player.seekToNextMediaItem() else player.seekToPreviousMediaItem()
            return true
        }
        // 到队列末尾时 Media3 的 seekToNextMediaItem 会静默不切；循环开着就按下标跳到另一头兜底
        if (base.value.repeat == RepeatMode.Off) return false
        player.seekTo(if (forward) 0 else player.mediaItemCount - 1, 0)
        return true
    }

    /** 恢复失败要给用户看得见的反馈，不能静默；被后来的切歌取消则不算失败。 */
    private fun watchResume(job: Deferred<Boolean>) {
        viewModelScope.launch {
            val ok = try {
                job.await()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                false
            }
            if (!ok && base.value.playbackNotice.isBlank()) {
                base.update { it.copy(playbackNotice = "暂时连不上播放器，请稍后再试") }
            }
        }
    }

    /** 随机、循环：播放器空着也能翻（先记进 state，装队列时再应用），并立刻落盘，不等 onEvents 回传。 */
    private fun toggleMode(player: MediaController?, action: String) {
        val state = base.value
        // 播放器里没歌时它的默认值（Off）不是用户看到的状态：以界面状态为准，不然休眠恢复后会翻不动
        val live = player != null && player.mediaItemCount > 0
        when (action) {
            "shuffle" -> {
                val next = if (live) !player.shuffleModeEnabled else !state.shuffle
                player?.shuffleModeEnabled = next
                base.value = state.copy(shuffle = next)
            }
            "repeat" -> {
                val current = if (live) player.repeatMode.toRepeatMode() else state.repeat
                val next = when (current) {
                    RepeatMode.Off -> RepeatMode.All
                    RepeatMode.All -> RepeatMode.One
                    RepeatMode.One -> RepeatMode.Off
                }
                player?.repeatMode = next.toPlayerRepeatMode()
                base.value = state.copy(repeat = next)
            }
            else -> return
        }
        persistCursor()
    }

    fun seek(position: Long) {
        val sleeping = dormant
        if (sleeping != null && (controller?.mediaItemCount ?: 0) == 0) {
            // 还没装进播放器：记下新位置，按播放时从这里开始
            val at = position.coerceAtLeast(0)
            dormant = sleeping.copy(cursor = sleeping.cursor.copy(positionMs = at))
            _position.value = at
            anchor.value = PositionAnchor(sleeping.current.key, at, SystemClock.elapsedRealtime())
            persistCursor()
            return
        }
        controller?.seekTo(position)
        progressJumpAllowed = true
        _position.value = position.coerceAtLeast(0)
    }

    /** 从队列里第 [index] 首开始放：只 seekTo，不换队列，所以不会清掉听歌模式的续流，也不会自动弹出播放页。 */
    fun playQueueIndex(index: Int) {
        if (index !in base.value.queue.indices) return
        if (dormant != null && (controller?.mediaItemCount ?: 0) == 0) {
            launchResume(index, 0L)
            return
        }
        val player = controller ?: return
        base.value.current?.let { PlayReportHub.userAction(it.source, PlayEndReason.ChangeQueue) }
        player.seekTo(index, 0)
        player.play()
    }

    /** 海报墙要用实际落位的下标继续放大同一首，不能用点击时的队列猜位置。 */
    fun moveQueueItemNext(index: Int, songKey: String): Int? {
        val player = controller ?: run {
            message("播放器尚未就绪")
            return null
        }
        val state = base.value
        val at = if (state.queue.getOrNull(index)?.key == songKey) index else state.queue.indexOfFirst { it.key == songKey }
        val track = state.canonicalQueue.getOrNull(at) ?: return null
        if (!editPlayNext(player, listOf(track))) return null
        return base.value.queue.indexOfFirst { it.key == songKey }.takeIf { it >= 0 }
    }

    /**
     * 手机点歌的上移 / 下移：[songKey]（点的时候在第 [from] 位）挪到第 [to] 位，语义同 Player.moveMediaItem。
     * 位置在这期间变了就按歌找回，挪动的距离不变。随机播放时 QueueShuffleOrder 把它接到新位置前一首的后面，
     * 和「下一首播放」一样。挪不成（播放器没好、队列正在换）返回 false。
     */
    fun moveQueueItem(from: Int, to: Int, songKey: String): Boolean {
        val player = controller ?: run {
            message("播放器尚未就绪")
            return false
        }
        if (!player.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS)) {
            message("播放器尚未就绪，请稍后再试")
            return false
        }
        materializeDormant(player)
        val state = base.value
        val at = if (state.queue.getOrNull(from)?.key == songKey) from else state.queue.indexOfFirst { it.key == songKey }
        if (at < 0) return false
        val target = (to + at - from).coerceIn(0, state.queue.lastIndex)
        if (player.mediaItemCount != state.queue.size || state.canonicalQueue.size != state.queue.size ||
            player.getMediaItemAt(at).mediaId != songKey
        ) {
            message("播放队列正在更新，请稍后再试")
            return false
        }
        if (target == at) return true
        player.moveMediaItem(at, target)
        // 手动排过的推荐，之后切推荐来源也不能删掉它（同 editPlayNext）
        aggregateActiveFeed?.let { feed -> feed.manualTrackIds += state.canonicalQueue[at].id }
        base.update { it.copy(queue = state.queue.moved(at, target), canonicalQueue = state.canonicalQueue.moved(at, target)) }
        return true
    }

    private val playNextMutex = Mutex()

    /**
     * 进 K 歌页：暂停着就接着放。按了「开始 K 歌」还停在暂停的舞台上，得再按一下播放。
     * 已经在放、或缓冲着等放的不动；队列还没装进播放器时按播放键的路子先恢复。
     */
    fun ensurePlaying() {
        val player = controller
        if (player != null && player.mediaItemCount > 0) {
            if (!player.playWhenReady) player.play()
        } else {
            transport("play")
        }
    }

    /**
     * 单曲菜单的「K 歌」：这首排到下一首并马上切过去，队列其余不动；正在放的就是它时只管接着放，
     * 队列是空的直接起播。
     */
    fun singNow(song: Song) {
        if (base.value.current?.key == song.key) {
            ensurePlaying()
            return
        }
        val track = canonicalForSong(song)
        viewModelScope.launch {
            playNextMutex.withLock {
                val player = awaitController()
                restoreJob?.await()
                if (player == null || controller !== player || !player.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS)) {
                    message("播放器尚未就绪，请稍后再试")
                    return@withLock
                }
                val state = base.value
                if (state.queue.isEmpty() && player.mediaItemCount == 0) {
                    val generation = beginPlaybackStart()
                    startTrack(track, listOf(track), null, openPlayer = false, origin = null, emptyQueueId = state.queueId, generation = generation)
                    return@withLock
                }
                val keys = track.sources.map { it.song.key }.toSet() + song.key
                val sleeping = dormant
                if (sleeping != null && player.mediaItemCount == 0) {
                    // 从磁盘接上的队列还没装进播放器：先装队列再跳，装队列那一下会把位置盖回原来那首。
                    // 改成插进休眠队列，按恢复的路子先解析这一首、一次装好
                    val existing = sleeping.songs.indexOfFirst { it.key in keys }
                    val at = if (existing >= 0) existing else sleeping.index + 1
                    if (existing < 0) {
                        val tracks = (state.canonicalQueue.takeIf { state.queue === sleeping.songs && it.size == sleeping.songs.size }
                            ?: sleeping.songs.map(::canonicalForSong)).toMutableList().apply { add(at, track) }
                        val songs = sleeping.songs.toMutableList().apply { add(at, preferredSong(track)) }
                        dormant = sleeping.copy(songs = songs)
                        base.update { it.copy(queue = songs, canonicalQueue = tracks) }
                    }
                    watchResume(launchResume(at, 0L))
                    return@withLock
                }
                // 马上就切过去，不报「已安排下一首播放」
                if (!editPlayNext(player, listOf(track), announce = false)) return@withLock
                // 刚插进去时控制器缓存的可用命令里还没有「下一首」，seekToNextMediaItem 会被静默丢掉；按下标跳
                val target = base.value.queue.indexOfFirst { it.key in keys }
                if (target < 0) return@withLock
                state.current?.let { PlayReportHub.userAction(it.source, PlayEndReason.ChangeQueue) }
                player.seekTo(target, 0)
                player.play()
            }
        }
    }

    fun playSongNext(song: Song) = playSongsNext(listOf(song))

    fun playSongsNext(songs: List<Song>) = playTracksNext(songs.map(::canonicalForSong), originForQueue(songs))

    fun playTracksNext(tracks: List<CanonicalTrack>, origin: PlaybackOrigin? = null) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            playNextMutex.withLock {
                val player = awaitController()
                restoreJob?.await()
                if (player == null || controller !== player || !player.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS)) {
                    message("播放器尚未就绪，请稍后再试")
                    return@withLock
                }
                val state = base.value
                val started = state.queue.isEmpty() && player.mediaItemCount == 0
                if (started) {
                    val first = tracks.first()
                    val generation = beginPlaybackStart()
                    if (!startTrack(first, listOf(first), null, openPlayer = false, origin = origin, emptyQueueId = state.queueId, generation = generation)) {
                        return@withLock
                    }
                }
                editPlayNext(player, tracks, started)
            }
        }
    }

    private fun editPlayNext(
        player: MediaController,
        requested: List<CanonicalTrack>,
        started: Boolean = false,
        announce: Boolean = true,
    ): Boolean {
        if (!player.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS)) {
            message("播放器尚未就绪，请稍后再试")
            return false
        }
        materializeDormant(player)
        val state = base.value
        // MediaController 的临时下标在跨过当前曲目的移动后可能偏一位，连续点击仍按实际播放的歌定位。
        val hint = player.currentMediaItemIndex
        val current = if (state.queue.getOrNull(hint)?.key == state.current?.key) hint
            else state.queue.indexOfFirst { it.key == state.current?.key }
        if (current !in state.queue.indices || player.mediaItemCount != state.queue.size ||
            state.canonicalQueue.size != state.queue.size || player.getMediaItemAt(current).mediaId != state.queue[current].key
        ) {
            message("播放队列正在更新，请稍后再试")
            return false
        }
        // 首曲可能解析成另一来源，起播后不能再把请求中的原曲加入一次。
        val requestedPicks = playNextPicks(if (started) requested.drop(1) else requested, state.queue, state.canonicalQueue)
            .filterNot { it.queueIndex == current }
        val (picks, skipped) = capPlayNext(requestedPicks)
        if (picks.isEmpty() && !started) {
            message("这首是当前歌曲")
            return false
        }
        val edits = playNextEdits(picks, state.queue.size, current, player.shuffleModeEnabled)
        if (edits.isNotEmpty()) {
            // 用户把推荐移到「下一首」就是手动安排了，之后切推荐来源也不能删掉它。
            aggregateActiveFeed?.let { feed -> picks.forEach { feed.manualTrackIds += it.track.id } }
            val songs = state.queue.toMutableList()
            val tracks = state.canonicalQueue.toMutableList()
            for (edit in edits) {
                when (edit) {
                    is PlayNextEdit.Move -> {
                        player.moveMediaItem(edit.from, edit.to)
                        songs.add(edit.to, songs.removeAt(edit.from))
                        tracks.add(edit.to, tracks.removeAt(edit.from))
                    }
                    is PlayNextEdit.Insert -> {
                        val queued = edit.tracks.map(::preferredSong)
                        player.addMediaItems(edit.at, queued.map(::mediaItem))
                        songs.addAll(edit.at, queued)
                        tracks.addAll(edit.at, edit.tracks)
                    }
                }
            }
            base.update { it.copy(queue = songs, canonicalQueue = tracks) }
        }
        if (!announce) return true
        val text = when {
            started && picks.isEmpty() -> "已播放「${state.queue[current].title}」"
            started -> "已开始播放所选 ${picks.size + 1} 首"
            picks.size == 1 -> "已安排「${picks.single().track.title}」下一首播放"
            else -> "已安排 ${picks.size} 首接着播放"
        }
        val capped = if (skipped > 0) " · 一次最多 $PLAY_NEXT_LIMIT 首，其余未加入" else ""
        message((if (player.repeatMode == Player.REPEAT_MODE_ONE && picks.isNotEmpty()) "$text · 单曲循环中，按「下一首」切换" else text) + capped)
        return true
    }

    /** 一首接到播放队列末尾（滑动的「加到播放队列」）；队列空着就直接放，已经在队列里只提示。 */
    fun addToQueue(song: Song) = enqueueSongs(listOf(song))

    /** 电视点歌台的搜索：聚合搜索跑完拿最终分组，不动搜索页的状态。 */
    suspend fun searchForKaraoke(query: String): List<CanonicalTrack> {
        val providers = enabledProviders()
        if (providers.isEmpty()) return emptyList()
        var groups = emptyList<CanonicalTrack>()
        searchEngine.search(query, providers).collect { update ->
            when (update) {
                is SearchUpdate.Groups -> groups = update.groups
                is SearchUpdate.FromCache -> groups = update.groups
                is SearchUpdate.Completed -> if (update.groups.isNotEmpty()) groups = update.groups
                else -> Unit
            }
        }
        return groups
    }

    /** 选伴奏的全网搜索：和搜索页同一个聚合搜索、同一份启用平台，各平台陆续回来就交出当时合并好的结果。 */
    fun searchForAccompaniment(query: String): kotlinx.coroutines.flow.Flow<List<CanonicalTrack>> = kotlinx.coroutines.flow.flow {
        val providers = enabledProviders()
        if (providers.isEmpty()) {
            emit(emptyList())
            return@flow
        }
        searchEngine.search(query, providers).collect { update ->
            when (update) {
                is SearchUpdate.Groups -> emit(update.groups)
                is SearchUpdate.FromCache -> emit(update.groups)
                is SearchUpdate.Completed -> emit(update.groups)
                else -> Unit
            }
        }
    }

    /**
     * 选伴奏的「我的歌单」：自建、导入 / 绑定的平台歌单和我的收藏（和搜索页「我的歌单」同一套规则），
     * 再加本地音乐（本地不在可搜的平台里，单独查本地库），不联网。
     */
    suspend fun searchMineForAccompaniment(query: String): List<PlaylistSongHit> = withContext(Dispatchers.IO) {
        val entriesByList = libraryDao.allEntriesOnce().groupBy { it.playlistId }
        val playlists = libraryDao.playlistsOnce()
            .filter { it.deletedAt == null }
            .sortedBy { it.createdAt }
            .map { playlist ->
                OwnPlaylist(
                    id = playlist.id,
                    name = playlist.name,
                    songs = entriesByList[playlist.id].orEmpty()
                        .sortedBy { it.position }
                        .mapNotNull { entry -> runCatching { json.decodeFromString<Song>(entry.payload) }.getOrNull() },
                )
            }
        val favorites = app.database.dao().songsOnce(PlaylistTransfer.FAVORITE_BUCKET)
            .mapNotNull { saved -> runCatching { json.decodeFromString<Song>(saved.payload) }.getOrNull() }
        val local = OwnPlaylist(
            id = "local",
            name = "本地音乐",
            songs = app.localLibrary.index.value.items.filter { it.onDevice }.map { it.song },
        )
        searchOwnPlaylists(playlists + local, favorites, query)
    }

    /** 点歌台点「唱过」里的一首，同 [orderTrack]。 */
    fun orderSong(song: Song, next: Boolean): String = orderTrack(canonicalForSong(song), next)

    /**
     * 点歌台点歌：[next] 时顶到下一首，否则接到队尾。已经在队列后面的，顶歌就挪到下一首、点歌只提示；
     * 已经唱过（在当前这首前面）的从原位置移出再接上。返回给手机看的话。
     */
    fun orderTrack(track: CanonicalTrack, next: Boolean): String {
        val state = base.value
        val title = track.title
        val keys = track.sources.mapTo(mutableSetOf()) { it.song.key }
        val current = state.queue.indexOfFirst { it.key == state.current?.key }
        var at = state.queue.indexOfFirst { it.key in keys }
        if (at < 0) at = state.canonicalQueue.indexOfFirst { it.id == track.id }
        if (at >= 0 && at == current) return "「$title」正在唱"
        if (at > current) {
            if (!next) return "「$title」已经点过了"
            moveQueueItemNext(at, state.queue[at].key)
            return "「$title」顶到下一首"
        }
        // 唱过的：先从前面移出来，再按新点的放
        if (at >= 0) removeQueueIndex(at, state.queue[at].key) ?: return "「$title」排不进去，请稍后再试"
        if (next) {
            playTracksNext(listOf(track))
            return "「$title」顶到下一首"
        }
        val player = controller
        if (player == null || base.value.queue.isEmpty()) {
            playTrack(track, openPlayer = false)
            return "已点「$title」"
        }
        materializeDormant(player)
        val song = preferredSong(track)
        player.addMediaItem(mediaItem(song))
        base.value = base.value.copy(queue = base.value.queue + song, canonicalQueue = base.value.canonicalQueue + track)
        return "已点「$title」"
    }

    /**
     * 播放队列里移出第 [index] 首（[songKey] 给了就按它核对，位置变了按歌找回）。正在放的这首不能移：
     * 停播、跳歌不该由一次滑动触发，返回 null 并提示。返回值交给撤销（[restoreQueueItem]）。
     */
    fun removeQueueIndex(index: Int, songKey: String? = null): QueueRemoval? {
        val player = controller ?: return null
        materializeDormant(player)
        val state = base.value
        val at = if (songKey == null || state.queue.getOrNull(index)?.key == songKey) {
            index
        } else {
            state.queue.indexOfFirst { it.key == songKey }
        }
        if (at < 0 || player.mediaItemCount != state.queue.size) return null
        if (!queueRemovalAllowed(at, player.currentMediaItemIndex, state.queue.size)) {
            if (at == player.currentMediaItemIndex) message("正在播放的歌不能移出队列")
            return null
        }
        val removal = QueueRemoval(at, state.queue[at], state.canonicalQueue.getOrNull(at))
        player.removeMediaItem(at)
        base.value = state.copy(
            queue = state.queue.toMutableList().apply { removeAt(at) },
            canonicalQueue = state.canonicalQueue.toMutableList().apply { if (at in indices) removeAt(at) },
        )
        return removal
    }

    /**
     * 撤销移出：插回原位置（队列变短了放末尾）。这首已经又在队列里了就不重复插；队列清空了不再放回。
     * 随机播放开着时插回的这首排在它前一首的紧后面（QueueShuffleOrder.cloneAndInsert），随机顺序不保证和原来一样。
     */
    fun restoreQueueItem(removal: QueueRemoval) {
        val player = controller ?: return
        materializeDormant(player)
        val state = base.value
        if (state.queue.isEmpty()) {
            message("播放队列已经清空，没有放回")
            return
        }
        val trackId = removal.track?.id
        if (state.queue.any { it.key == removal.song.key } || (trackId != null && state.canonicalQueue.any { it.id == trackId })) return
        val at = queueRestoreAt(removal.index, state.queue.size)
        player.addMediaItem(at, mediaItem(removal.song))
        base.value = state.copy(
            queue = state.queue.toMutableList().apply { add(at, removal.song) },
            canonicalQueue = removal.track?.let { track ->
                state.canonicalQueue.toMutableList().apply { add(at.coerceAtMost(size), track) }
            } ?: state.canonicalQueue,
        )
    }

    /** 第 [hint] 位原来是 [track]；解析、换源要等一阵，期间“下一首播放”可能把它挪了位：按歌找回现在的位置，不在队列里了返回 -1。 */
    private fun queueIndexOf(track: CanonicalTrack, hint: Int): Int {
        val queue = base.value.canonicalQueue
        return if (queue.getOrNull(hint)?.id == track.id) hint else queue.indexOfFirst { it.id == track.id }
    }

    /**
     * 播放器报的当前曲目对到队列里的哪一首。按 mediaId（就是 [Song.key]）认，不按下标：
     * 队列刚换、播放器还停在上一份队列上时下标会指到别的歌，界面就会先跳到一首不相干的歌上。
     */
    private fun queueSongFor(player: Player): Song? {
        val id = player.currentMediaItem?.mediaId
        if (!id.isNullOrBlank()) return base.value.queue.firstOrNull { it.key == id }
        return base.value.queue.getOrNull(player.currentMediaItemIndex)
    }

    fun clearQueue() {
        ++playbackStartGeneration
        directPlayJob?.cancel()
        _playlists.update { it.copy(listenActive = "", listenStarting = "", quickListenStarting = false) }
        activeFeed = null
        stopAggregateListen()
        resetQualitySession()
        dormant = null
        resolvedSources.clear()
        prefetchedNotices.clear()
        controller?.clearMediaItems()
        controller?.stop()
        _position.value = 0
        base.value = base.value.copy(current = null, currentTrack = null, currentSource = null, duration = 0, queue = emptyList(), canonicalQueue = emptyList(), queueId = base.value.queueId + 1, playerOpen = false, posterOpen = false)
    }

    fun openDeepLink() {
        val link = base.value.deepLink
        if (link.isBlank()) return
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            getApplication<Application>().startActivity(intent)
        }
        base.value = base.value.copy(deepLink = "")
    }

    private fun startFloatingLyrics() {
        viewModelScope.launch {
            _settingsReady.first { it }
            settingsState.map { it.floatingLyricsEnabled }.distinctUntilChanged().collect {
                syncSavedFloatingLyrics()
            }
        }
    }

    private suspend fun syncSavedFloatingLyrics() = floatingLyricsCommandMutex.withLock {
        // 等手动命令完成再读落盘值，避免恢复流程重放已回滚的启动请求。
        val enabled = app.settings.state.first().floatingLyricsEnabled
        if (enabled != FloatingLyricsService.overlayAttached.value ||
            (enabled && !FloatingLyricsService.hasPermission(app))) {
            FloatingLyricsService.sync(app, enabled)
        }
    }

    private fun startPlaybackIsland() {
        viewModelScope.launch {
            _settingsReady.first { it }
            settingsState.map { it.playbackIslandMode }.distinctUntilChanged().collect { mode ->
                PlaybackIslandService.sync(app, mode)
            }
        }
    }

    private fun startLyricon() {
        viewModelScope.launch {
            // 等本机真实设置落下一帧再注册，不能把用户已关闭的互通短暂打开。
            _settingsReady.first { it }
            combine(base, settingsState) { ui, settings ->
                val song = ui.current
                LyriconTrackInput(
                    song = song,
                    durationMs = ui.duration,
                    lyricsRaw = ui.lyrics,
                    lyricsReady = song != null && ui.lyricsKey == song.key,
                    lyricText = settings.lyricText,
                    subline = settings.lyricStage.subline,
                    playing = ui.playing,
                    providerEnabled = settings.lyriconProviderEnabled,
                    subscriberEnabled = settings.lyriconSubscriberEnabled,
                )
            }.distinctUntilChanged().collectLatest { input ->
                // 简繁、拆双语和罗马音都走现有管线；快速切歌时取消上一首的转换。
                val update = withContext(Dispatchers.Default) { LyriconMapper.prepare(input) }
                lyricon.update(update)
            }
        }
        viewModelScope.launch {
            _settingsReady.first { it }
            // 直接复用 UI 的 100ms 本地时钟，不读取 MediaSession 最长三秒才推送的快照。
            position.collect(lyricon::updatePosition)
        }
    }

    private fun startSuperLyric() {
        val publisher = superLyric ?: return
        viewModelScope.launch {
            _settingsReady.first { it }
            combine(base, settingsState) { ui, settings ->
                val song = ui.current
                SuperLyricTrackInput(
                    song = song,
                    durationMs = ui.duration,
                    lyricsRaw = ui.lyrics,
                    lyricsReady = song != null && ui.lyricsKey == song.key,
                    lyricText = settings.lyricText,
                    subline = settings.lyricStage.subline,
                    enabled = settings.superLyricEnabled,
                )
            }.distinctUntilChanged().collectLatest { input ->
                publisher.update(input)
            }
        }
    }

    private var lyricsJob: Job? = null

    /** 取回来的一首歌词，和顺手补到的封面（公共兜底给的；没有就是空串）。 */
    private class FetchedLyrics(val lyrics: String, val cover: String)

    private fun loadLyrics(song: Song) {
        // 快速切歌时上一首的请求可能比新歌晚返回，只保留最新一次
        lyricsJob?.cancel()
        // 自动接歌预载下一首时已经取过：换页点上直接有，第一句不会已经过去。
        // 预取那次没取到（多半是网络一时不通）就当没有，现取一次
        val prefetched = lyricsPrefetch?.takeIf { it.first == song.key }?.second
        lyricsJob = viewModelScope.launch {
            val fetched = prefetched?.let { awaitPrefetched(it) }?.takeIf { it.lyrics.isNotBlank() } ?: fetchLyrics(song)
            // 预取命中时上面不挂起：让出一下，等这次换歌的 onEvents 把 current 换成这首再读
            yield()
            if (!isActive) return@launch
            // 请求完成后再读 base：先取 base.value 再挂起会把请求期间更新的当前歌曲、播放状态写回旧值
            val state = base.value
            val currentSong = state.current ?: return@launch
            if (currentSong.key != song.key) return@launch
            val finalLyrics = fetched.lyrics
            val cover = fetched.cover
            val current = if (cover.isNotBlank()) currentSong.copy(cover = cover) else currentSong
            val currentSource = state.currentSource?.let { source ->
                if (cover.isNotBlank() && source.song.key == song.key) source.copy(song = source.song.copy(cover = cover)) else source
            }
            val currentTrack = state.currentTrack?.let { track ->
                if (cover.isNotBlank()) track.copy(cover = cover) else track
            }
            base.value = state.copy(
                current = current,
                currentSource = currentSource,
                currentTrack = currentTrack,
                queue = if (cover.isBlank()) state.queue else state.queue.map { if (it.key == song.key) it.copy(cover = cover) else it },
                lyrics = finalLyrics,
                lyricsKey = song.key,
            )
        }
    }

    /** 预取的那份；被取消或出错就当没有，回去现取。 */
    private suspend fun awaitPrefetched(task: Deferred<FetchedLyrics>): FetchedLyrics? = try {
        task.await()
    } catch (cancel: CancellationException) {
        currentCoroutineContext().ensureActive()
        null
    } catch (_: Exception) {
        null
    }

    /**
     * 自动接歌预载下一首地址时顺手把歌词取进缓存（见 [lyricsPrefetch]），同一首只取一次。
     * 唱词时间也随之登记给播放服务，换页点按两首的歌词挑。
     */
    private fun prefetchLyrics(song: Song) {
        if (song.key.isBlank() || lyricsPrefetch?.first == song.key) return
        lyricsPrefetch = song.key to viewModelScope.async { fetchLyrics(song) }
    }

    /**
     * 取一首歌的歌词：下载的歌先读同名 .lrc，本地歌由本地音乐库决定用哪份，其余问平台；
     * 都没有再用公共歌词兜底（封面缺了也一并补）。顺手把唱词时间登记给自动接歌（[CrossfadeLyrics]）。
     */
    private suspend fun fetchLyrics(song: Song): FetchedLyrics {
        // 下载的歌把歌词存成了同名 .lrc：先从本机读，断网也能出词
        val downloadFile = if (song.source == LOCAL_SOURCE) null else downloadFilePath(song)
        val savedLyrics = downloadFile?.let { withContext(Dispatchers.IO) { LocalLrc.readSidecar(it) } }
        val nativeLyrics = savedLyrics ?: try {
            // 本地歌：同名 .lrc 或匹配到的平台的歌词，由本地音乐库决定用哪份
            if (song.source == LOCAL_SOURCE) {
                app.localLibrary.lyrics(song, settingsState.value.cookies)
            } else {
                app.repository.lyrics(song, cookieFor(song.source))
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            ""
        }
        val needCover = song.cover.isBlank()
        val fallback = if (settingsState.value.metadataFallback && (nativeLyrics.isBlank() || needCover)) {
            CommunityMetadata.fetch(song, needLyrics = nativeLyrics.isBlank(), needCover = needCover)
        } else {
            null
        }
        val finalLyrics = nativeLyrics.ifBlank { fallback?.lyrics.orEmpty() }
        // 在线播这首下载歌时顺手把歌词补存下来，老下载不用重下也能离线看词
        if (downloadFile != null && savedLyrics == null && finalLyrics.isNotBlank()) {
            withContext(Dispatchers.IO) { LocalLrc.writeSidecar(downloadFile, finalLyrics) }
        }
        val span = withContext(Dispatchers.Default) { LyricPipeline.sungSpan(LyricsParser.parse(finalLyrics).lines) }
        CrossfadeLyrics.put(song.key, span)
        return FetchedLyrics(finalLyrics, fallback?.cover.orEmpty())
    }

    /** 正在放的是下载完成的本机文件时，返回音频文件本身（歌词就在它旁边）。 */
    private fun downloadFilePath(song: Song): File? {
        if (!song.url.startsWith("file:")) return null
        val path = Uri.parse(song.url).path ?: return null
        return File(path)
    }

    /** 评论始终落到实际平台曲目上；本地歌先取用户已经选好的平台匹配。 */
    private fun commentTarget(song: Song): Song? = if (song.source == LOCAL_SOURCE) {
        app.localLibrary.index.value.matchOf(song.id)
    } else {
        song
    }

    fun supportsComments(song: Song): Boolean =
        commentTarget(song)?.let { app.repository.supportsComments(it.source) } == true

    /** 相似歌曲落到歌曲的平台归属上；本地歌先取用户已经选好的平台匹配。 */
    private fun similarTarget(song: Song): Song? {
        if (song.source == LOCAL_SOURCE) return app.localLibrary.index.value.matchOf(song.id)
        if (app.repository.supportsSimilarSongs(song.source)) return song
        // 洛雪/卡密只是取流通道，不能改变平台归属；回到这次点播的原平台曲目再判断
        return base.value.currentTrack?.sources?.firstOrNull()
            ?.takeIf { app.repository.supportsSimilarSongs(it.providerId) }
            ?.song
    }

    fun supportsSimilarSongs(song: Song): Boolean =
        similarTarget(song)?.let { app.repository.supportsSimilarSongs(it.source) } == true

    suspend fun songComments(song: Song, page: Int, limit: Int = 20): com.github.mytv.music.data.SongCommentPage {
        val target = commentTarget(song)
            ?: throw UnsupportedOperationException("本地歌还没有匹配平台版本，先在歌曲信息里选择匹配")
        return app.repository.comments(target, cookieFor(target.source), page, limit)
    }

    /**
     * 收藏到平台账号（汽水的「我喜欢的音乐」）。和本机收藏是两件事：这个写去平台，
     * 换设备也在。平台没实现、没登录、接口报错都转成一条提示，不让界面崩。
     */
    fun collectOnPlatform(song: Song) {
        val provider = song.source
        if (provider.isBlank() || !app.repository.supportsCollect(provider)) {
            base.value = base.value.copy(playbackNotice = "${providerName(provider)}暂不支持收藏到账号")
            return
        }
        val cookie = cookieFor(provider)
        if (cookie.isBlank()) {
            base.value = base.value.copy(playbackNotice = "请先登录${providerName(provider)}再收藏")
            return
        }
        viewModelScope.launch {
            val message = try {
                app.repository.collectTrack(provider, cookie, song)
                "已收藏《${song.title}》到${providerName(provider)}账号"
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                error.message ?: "收藏失败"
            }
            base.value = base.value.copy(playbackNotice = message)
        }
    }

    private var notifLyricsKey: String? = null
    private var notifLyricLines: List<LyricLine> = emptyList()

    /**
     * 系统媒体条按设置把歌名或歌手换成当前句；Flyme 则复用同一份解析结果更新通知 ticker。
     * 每个进度 tick（100ms）比对一次，只在文字变化时替换元数据或重发通知。
     */
    private fun syncNotificationLyrics(positionMs: Long) {
        val player = controller ?: run {
            flymeLyrics.update(null)
            return
        }
        val song = base.value.current ?: run {
            flymeLyrics.update(null)
            return
        }
        val item = player.currentMediaItem ?: run {
            flymeLyrics.update(null)
            return
        }
        if (item.mediaId != song.key) {
            flymeLyrics.update(null)
            return
        }
        val settings = settingsState.value
        val configured = settings.notificationLyricsMode
        // 只有选了蓝牙歌词才需要查路由；其他模式不受路由影响，别为它们创建探测音轨
        if (configured == NotificationLyricsMode.Bluetooth) mediaOutputRoute.refresh()
        // 播放停止后不留最后一句歌词：通知栏和车机都回到歌名、歌手。
        // 队列里还有下一首时不在这里还原，免得切歌瞬间先闪一下原歌名
        val stopped = player.playbackState == Player.STATE_IDLE ||
            (player.playbackState == Player.STATE_ENDED && !player.hasNextMediaItem())
        val mode = if (stopped) {
            NotificationLyricsMode.Off
        } else {
            effectiveNotificationLyricsMode(configured, mediaOutputRoute.route.value)
        }
        // 歌词还是上一首的（新歌还没取回来）：两处都清掉，不能继续显示上一首。
        val key = base.value.lyricsKey
        if (stopped || key.isBlank() || key != song.key) {
            flymeLyrics.update(null)
            updateNotificationMetadata(item, resolveNotificationLyricsMetadata(mode, song.title, song.artist, null))
            return
        }
        // 普通 Android 且没开媒体条歌词时不解析歌词；Flyme 不受媒体条替换模式开关影响。
        if (mode == NotificationLyricsMode.Off && !flymeLyrics.supported) {
            updateNotificationMetadata(item, resolveNotificationLyricsMetadata(mode, song.title, song.artist, null))
            return
        }
        // 按歌词文字设置拆双语、简转繁（罗马音这里用不上）；转换放后台，算好之前先清掉旧句。
        val text = settings.lyricText.copy(autoRomanize = false)
        val raw = base.value.lyrics
        val cacheKey = key + "#" + raw.hashCode() + "#" + text.hashCode()
        if (notifLyricsKey != cacheKey) {
            notifLyricsKey = cacheKey
            notifLyricLines = emptyList()
            viewModelScope.launch {
                val lines = withContext(Dispatchers.Default) { LyricPipeline.prepare(raw, text).lines }
                if (notifLyricsKey == cacheKey) notifLyricLines = lines
            }
        }
        val line = notifLyricLines.getOrNull(LyricsParser.activeLineIndex(notifLyricLines, positionMs))
            ?.text?.trim().orEmpty()
        val metadata = if (mode == NotificationLyricsMode.Bluetooth) {
            // 车机一般只看歌名：歌名放歌词，歌手行保留“歌名 - 歌手”，仍能看出是哪首歌
            resolveBluetoothLyricsMetadata(song.title, song.artist, line)
        } else {
            resolveNotificationLyricsMetadata(mode, song.title, song.artist, line)
        }
        val metadataChanged = updateNotificationMetadata(item, metadata)
        flymeLyrics.update(line, deferToMedia3 = metadataChanged)
    }

    /**
     * 只改当前曲目的歌名和歌手：地址和 mediaId 不变，ExoPlayer 走仅元数据更新，不会重新加载歌曲。
     * 返回是否真的替换了元数据；Flyme 借此让 Media3 的重建成为唯一一次通知发布。
     */
    private fun updateNotificationMetadata(
        item: MediaItem,
        metadata: NotificationLyricsMetadata,
    ): Boolean {
        if (item.mediaMetadata.title?.toString() == metadata.title &&
            item.mediaMetadata.artist?.toString() == metadata.artist
        ) return false
        // HLS / DASH / SmoothStreaming 源不支持仅更新元数据，替换会把整首歌重新加载，这类音源保持原始歌名和歌手
        val path = item.localConfiguration?.uri?.path.orEmpty().lowercase()
        if (path.endsWith(".m3u8") || path.endsWith(".mpd") || path.endsWith(".ism") || path.endsWith(".sdp")) return false
        val player = controller ?: return false
        val mediaMetadata = item.mediaMetadata.buildUpon()
            .setTitle(metadata.title)
            .setArtist(metadata.artist)
            .build()
        player.replaceMediaItem(
            player.currentMediaItemIndex,
            item.buildUpon().setMediaMetadata(mediaMetadata).build(),
        )
        return true
    }

    private fun canonicalForSong(song: Song): CanonicalTrack {
        val providerId = song.source.ifBlank { settingsState.value.provider }
        val track = TrackMatcher.singleSource(song, providerName(providerId), providerId, cookieFor(providerId))
        // 本地歌的标签常是“Track 01 / 未知歌手”，按标题歌手时长算的规范 id 会撞车，
        // 队列按 id 去重时就把别的歌吞掉了；本地歌的身份本来就唯一，直接用它
        return if (providerId == LOCAL_SOURCE) track.copy(id = song.key) else track
    }

    private fun preferredSong(track: CanonicalTrack): Song {
        localFileFor(track)?.let { (source, url) ->
            return source.song.copy(url = url)
        }
        val policy = if (track.sources.firstOrNull()?.providerId == YUNTING_SOURCE) {
            yuntingPolicy()
        } else {
            resolver.buildPolicy(track, null)
        }
        val source = resolver.orderCandidates(track, null, emptySet(), policy).firstOrNull()
        if (source == null) {
            // 来源平台被关掉、又没有允许的候选：清掉地址，让 onMediaItemTransition 走
            // resolveQueueItem → resolvePlayable 的自动匹配/洛雪兜底，而不是直接放来源平台的地址
            val fallback = track.sources.first().song
            return if (fallback.source != LOCAL_SOURCE) fallback.copy(url = "") else fallback
        }
        val song = source.song
        // 列表里的 url 不一定能直接放，切歌时交回解析器重新取流：
        //  - 汽水：可能是试听或加密流，要签名/解密；
        //  - Apple：url 恒为 30 秒试听片段（previews[0]），整曲是 Widevine 加密的 HLS，
        //    只有 playableStream 才拿得到。不清掉的话 onMediaItemTransition 看到 url 非空
        //    就直接放片段，永远不会解析，DRM 三件套也就挂不上 MediaItem。
        //  - 用户锁了音质时，所有网络源都不能复用加入队列前那条地址：它可能是 Auto 选的
        //    低档、别的账号权益或已经过期的 CDN 地址。本地文件不受音质偏好影响。
        val lockedQuality = effectiveAudioQuality() != AudioQuality.Auto
        return if (song.source in NEEDS_RESOLVE_ON_SWITCH || (lockedQuality && song.source != LOCAL_SOURCE)) {
            song.copy(url = "")
        } else {
            song
        }
    }

    /**
     * 这台设备上现成的文件：本地音乐里扫到、文件还在的本地歌（content:// 地址），或下载完成的歌（file://）。
     * 只查内存，不碰文件；文件其实已经没了的话播放器会报错，再走 onPlayerError 换源。
     */
    private fun localFileFor(track: CanonicalTrack): Pair<TrackSource, String>? {
        track.sources.firstOrNull { it.providerId == LOCAL_SOURCE }?.let { source ->
            val item = app.localLibrary.playableItem(source.song.id) ?: return@let
            // 显示信息以本地音乐库现在算出来的为准（匹配、标题设置可能已经变了）
            return source.copy(song = item.song, availability = Availability.Playable) to item.row.uri
        }
        val records = downloads.value
        if (records.isEmpty()) return null
        for (source in track.sources) {
            val record = records.firstOrNull { it.key == source.song.key && it.state == DOWNLOAD_DONE } ?: continue
            val file = File(record.path)
            if (file.exists() && file.length() > 0) return source to Uri.fromFile(file).toString()
        }
        return null
    }

    private fun historySong(song: Song): Song = song.forStorage()

    private fun noSourceMessage(track: CanonicalTrack, resolution: Resolution): String {
        val attempts = (resolution as? Resolution.None)?.attempts.orEmpty()
        // 本地歌放不了：原因由本地音乐库给（只在原设备上 / 文件不在了），比“都没有返回地址”说得清楚
        attempts.firstOrNull { it.source.providerId == LOCAL_SOURCE }?.let { return it.reason }
        val reasons = attempts.map { it.reason }
        val tried = attempts.map { it.source.providerName }.distinct()
        // 用户明确点了洛雪却没用上：把脚本报的原因带出来，不然只剩一句“都没有返回地址”
        if (attempts.any { it.source.providerId == LxPlatform.PROVIDER_ID }) {
            app.repository.customSourceFailure().takeIf { it.isNotBlank() }?.let { return "洛雪：$it" }
        }
        return when {
            // 汽水扫码会话过期：把「请重新扫码」说到前面，技术原文只在日志里
            reasons.any { it.contains("登录已过期") } ->
                reasons.first { it.contains("登录已过期") }.substringBefore("（")
            reasons.any { it.contains("签名器") } -> reasons.first { it.contains("签名器") }
            // 汽水 1000006 = 私有请求被拒，不是「这首歌要会员」；把具体原因摆出来
            reasons.any { it.contains("1000006") } -> reasons.first { it.contains("1000006") }
            reasons.any { it.contains("安全验证") } -> reasons.first { it.contains("安全验证") }
            reasons.any { it.contains("登录") || it.contains("会员") } -> "这首歌需要登录或会员后才能播放"
            reasons.any { it.contains("试听") } -> "只有试听片段可用，请在设置中允许试听"
            // 会员曲的兜底不再拿「需要会员」盖住真实原因（签名/网络/接口拒绝都可能走到这里）
            track.sources.any { it.song.isVip } ->
                reasons.firstOrNull { it.isNotBlank() }?.let { "这首歌需要会员或登录后才能播放（$it）" }
                    ?: "这首歌需要会员或登录后才能播放"
            track.sources.any { it.isPreview } -> "只有试听片段可用，请在设置中允许试听"
            tried.isNotEmpty() -> "已尝试${tried.joinToString("、")}，都没有返回可播放地址"
            else -> "暂无可用播放源"
        }
    }

    private data class AutoResolution(
        val track: CanonicalTrack,
        val resolution: Resolution,
    )

    /** 「按顺序」逐个平台试播的结果：可能试成了，也可能只补配了候选、留给正常解析。 */
    private data class OrderedResolution(val track: CanonicalTrack, val resolution: AutoResolution? = null)

    /**
     * 洛雪要的平台变体轨道里没有时，按歌曲信息并发补配（只补缺失的平台）；
     * 配不到、单个平台或总时限超时就丢掉对应结果，用已有的。
     */
    private suspend fun expandTrackForLx(track: CanonicalTrack): CanonicalTrack {
        val original = track.sources.firstOrNull()?.song ?: return track
        val missing = LX_SCRIPT_PROVIDERS.filter { providerId ->
            track.sources.none { it.providerId == providerId } && app.repository.supportsCustomSource(providerId)
        }
        if (missing.isEmpty()) return track
        val matched = withTimeoutOrNull(LX_EXPAND_TIMEOUT_MS) {
            coroutineScope {
                missing.map { providerId ->
                    async {
                        withTimeoutOrNull(AUTO_MATCH_TIMEOUT_MS) {
                            runCatching { matchJob.matchOne(original, providerId) }.getOrElse { error ->
                                if (error is CancellationException) throw error
                                null
                            }
                        }
                    }
                }.map { it.await() }
            }
        } ?: return track
        var current = track
        // 按 LX_SCRIPT_PROVIDERS 的顺序合并，并发完成先后不影响结果
        missing.forEachIndexed { index, providerId ->
            val result = matched[index] ?: return@forEachIndexed
            val song = result.song ?: return@forEachIndexed
            current = TrackMatcher.withSource(
                current,
                TrackSource(providerId, providerName(providerId), song, result.score, result.method),
            )
        }
        return current
    }

    /**
     * 「按顺序」播放：来源平台可以插队（用户从哪个平台点开的就先放哪个），其余平台严格按
     * 「音乐源」页的顺序。从某个平台的歌单（尤其是洛雪）起播时，轨道里往往只有来源平台那一个
     * 变体，来源没会员或放不了就直接落到洛雪——酷我虽然排在洛雪前面，却因为没有对应歌曲
     * 从来没被尝试过。这里按顺序逐个补配并单独取流，第一个能放的直接用；
     * 排在后面的平台不白检索，全都不行再交给正常解析的兜底。
     */
    private suspend fun resolveInUserOrder(
        track: CanonicalTrack,
        excludeProviders: Set<String>,
        forDownload: Boolean,
    ): OrderedResolution? {
        val aggregation = settingsState.value.aggregation
        val original = track.sources.firstOrNull()?.song ?: return null
        val order = aggregation.orderedAttempts(track.sources.firstOrNull()?.providerId)
            .filterNot { it in excludeProviders }
        if (order.isEmpty()) return null
        val searchable = base.value.providers.asSequence().filter { it.search }.map { it.id }.toSet()
        var current = track
        var lxExpanded = false
        return withTimeoutOrNull(PRIORITY_ORDER_TIMEOUT_MS) {
            for (providerId in order) {
                if (providerId == LxPlatform.PROVIDER_ID) {
                    if (!lxExpanded) {
                        // 洛雪没有自己的歌：先把脚本能用的平台变体补出来，伪源才有候选
                        lxExpanded = true
                        current = expandTrackForLx(current)
                    }
                } else if (current.sources.none { it.providerId == providerId }) {
                    if (providerId !in searchable) continue
                    val match = withTimeoutOrNull(AUTO_MATCH_TIMEOUT_MS) {
                        runCatching { matchJob.matchOne(original, providerId) }.getOrElse { error ->
                            if (error is CancellationException) throw error
                            null
                        }
                    } ?: continue
                    val song = match.song ?: continue
                    current = TrackMatcher.withSource(
                        current,
                        TrackSource(providerId, providerName(providerId), song, match.score, match.method),
                    )
                }
                val resolution = resolver.resolve(
                    current,
                    null,
                    excludeProviders,
                    SourcePolicy(
                        mode = PlaybackMode.Priority,
                        priority = listOf(providerId),
                        pinnedProvider = null,
                        allowPreview = aggregation.allowPreview && !forDownload,
                        allowedProviders = setOf(providerId, LOCAL_SOURCE),
                    ),
                )
                if (resolution is Resolution.Ready) {
                    return@withTimeoutOrNull OrderedResolution(
                        current,
                        AutoResolution(current, resolution),
                    )
                }
            }
            OrderedResolution(current)
        }
    }

    /**
     * 云听电台的解析策略：候选锁死云听自己。
     *
     * 云听没有搜索能力，「音乐源」设置页只列能搜索的平台，所以它没有开关、也永远不在
     * 启用列表里；不在这里显式放行，从云听歌单开的歌会被「只走已启用的音乐源」挡成
     * 一条候选都不剩。同理也不能自动匹配或洛雪兜底——直播和当天回听在别的平台没有对应录音。
     */
    private fun yuntingPolicy() = SourcePolicy(
        mode = settingsState.value.aggregation.playbackMode,
        priority = listOf(YUNTING_SOURCE),
        pinnedProvider = null,
        allowPreview = settingsState.value.aggregation.allowPreview,
        allowedProviders = setOf(YUNTING_SOURCE, LOCAL_SOURCE),
    )

    /**
     * 播放时实际交给播放器的取流地址，按来源曲目键记一份。平台每次重新取流给的签名地址
     * 可能都不一样，而播放缓存是按地址存的：下载时先用这条地址去缓存里找，才命得中。
     */
    private val playbackStreamUrls = ConcurrentHashMap<String, String>()

    private suspend fun resolvePlayable(
        track: CanonicalTrack,
        pinnedProvider: String? = null,
        excludeProviders: Set<String> = emptySet(),
        forDownload: Boolean = false,
    ): AutoResolution {
        val result = resolvePlayableInternal(track, pinnedProvider, excludeProviders, forDownload)
        if (!forDownload) {
            val ready = result.resolution as? Resolution.Ready
            if (ready != null && !ready.isPreview && ready.url.startsWith("http", ignoreCase = true)) {
                playbackStreamUrls[ready.source.song.key] = ready.url
            }
        }
        return result
    }

    private suspend fun resolvePlayableInternal(
        track: CanonicalTrack,
        pinnedProvider: String? = null,
        excludeProviders: Set<String> = emptySet(),
        forDownload: Boolean = false,
    ): AutoResolution {
        if (track.sources.any { it.providerId == LOCAL_SOURCE }) return resolveLocal(track, excludeProviders)
        // 云听电台只能走云听：直播流和当天回听在别的平台没有对应录音，按歌名歌手自动匹配出来的是
        // 另一首歌，洛雪也无歌可递。所以候选锁死云听，取不到就原样报错，不换源、不兜底、不匹配
        if (track.sources.firstOrNull()?.providerId == YUNTING_SOURCE) {
            return AutoResolution(
                track,
                resolver.resolve(track, null, excludeProviders, yuntingPolicy()),
            )
        }
        // 洛雪按平台递歌：点了或固定了洛雪，而轨道里缺脚本声明的平台时，先按歌曲信息把变体
        // 配出来（MatchJob 带 30 天缓存），不然单平台的歌递不进脚本，只会静默回退到原平台
        val aggregation = settingsState.value.aggregation
        val settingsPinned = aggregation
            .takeIf { it.playbackMode == PlaybackMode.Pinned }?.pinnedProvider
        val lxPinned = pinnedProvider == LxPlatform.PROVIDER_ID ||
            (pinnedProvider == null && settingsPinned == LxPlatform.PROVIDER_ID)
        val pinnedExpanded = if (lxPinned) expandTrackForLx(track) else track
        // 下载只要整曲：试听片段和无损档位一样会被平台降级，回退时也优先能下整曲的源
        fun policyFor(item: CanonicalTrack) = resolver.buildPolicy(item, pinnedProvider).let {
            if (forDownload) it.copy(allowPreview = false, pinnedProvider = null) else it
        }
        // 「按顺序」：来源平台先插队，其余按「音乐源」顺序逐个补配试流；
        // 手动指定过平台的（pinnedProvider）不插队，点谁放谁
        val ordered = if (aggregation.playbackMode == PlaybackMode.Priority && pinnedProvider == null) {
            resolveInUserOrder(pinnedExpanded, excludeProviders, forDownload)
        } else {
            null
        }
        ordered?.resolution?.let { return it }
        val effective = ordered?.track ?: pinnedExpanded
        val initial = resolver.resolve(
            effective,
            pinnedProvider,
            excludeProviders,
            policyFor(effective),
        )
        if (initial is Resolution.Ready) {
            return AutoResolution(effective, initial)
        }

        var current = effective
        var last: Resolution = initial
        // 洛雪万能兜底：单平台歌（Apple/Spotify/汽水/B站等）原生解析失败后，按歌曲信息补配洛雪
        // 平台变体，再让洛雪伪源单独试一次——否则这些歌单永远轮不到脚本
        val lxEnabled = LxPlatform.PROVIDER_ID in aggregation.enabledProviders
        if (lxEnabled && !lxPinned) {
            val expanded = expandTrackForLx(effective)
            if (expanded.sources.size > effective.sources.size) {
                // 排除所有原生变体（含刚补配的平台），让洛雪伪源成为唯一候选，只试脚本；
                // 洛雪内部仍能拿到全部平台变体，脚本失败再回退原生自动匹配
                val nativeExclude = excludeProviders + expanded.sources.map { it.providerId }
                val lxResolution = resolver.resolve(expanded, pinnedProvider, nativeExclude, policyFor(expanded))
                if (lxResolution is Resolution.Ready) {
                    return AutoResolution(expanded, lxResolution)
                }
                if ((lxResolution as? Resolution.None)?.attempts?.isNotEmpty() == true) last = lxResolution
            }
        }

        val original = effective.sources.firstOrNull()?.song
            ?: return AutoResolution(effective, last)
        // 自动匹配的排除集合只看原始轨道：expand 补配出来的变体只是给洛雪的，不能把原生平台误排除
        val attempted = (effective.sources.map { it.providerId } + excludeProviders).toMutableSet()
        for (providerId in autoMatchProviders(attempted)) {
            val result = withTimeoutOrNull(AUTO_MATCH_TIMEOUT_MS) {
                runCatching { matchJob.matchOne(original, providerId) }.getOrNull()
            } ?: continue
            val song = result.song ?: continue
            current = TrackMatcher.withSource(
                current,
                TrackSource(
                    providerId = providerId,
                    providerName = providerName(providerId),
                    song = song,
                    matchScore = result.score,
                    matchMethod = result.method,
                ),
            )
            val resolution = resolver.resolve(
                current,
                pinnedProvider,
                excludeProviders,
                policyFor(current),
            )
            if (resolution is Resolution.Ready) {
                return AutoResolution(current, resolution)
            }
            last = resolution
        }
        return AutoResolution(current, last)
    }

    /**
     * 本地歌的解析：先问本地音乐库（本机文件 → 云端副本 → 匹配到的平台版本）；
     * 这台设备上从没扫到过、也没有匹配记录（别的设备加进歌单的）时，「没有文件时用平台版本」开着
     * 就按歌名歌手走一遍现有的自动匹配。都不行返回 None，原因记在本地那条尝试里；歌单条目不动。
     * 刚放失败的本机文件或云端副本（[excludeProviders] 里有 local）不再拿回来：两者是同一份内容，
     * 格式放不了换哪份都一样，直接去平台版本，免得在同一个坏文件上来回重试。
     */
    private suspend fun resolveLocal(track: CanonicalTrack, excludeProviders: Set<String>): AutoResolution {
        val source = track.sources.first { it.providerId == LOCAL_SOURCE }
        val failedBefore = LOCAL_SOURCE in excludeProviders
        val outcome = app.localLibrary.resolve(source.song, skipFile = failedBefore, skipCloud = failedBefore)
        if (outcome is LocalPlayable.File) {
            val ready = source.copy(song = outcome.song, availability = Availability.Playable)
            val updated = track.copy(sources = track.sources.map { if (it.providerId == LOCAL_SOURCE) ready else it })
            return AutoResolution(updated, Resolution.Ready(ready, outcome.uri, isPreview = false))
        }
        if (outcome is LocalPlayable.Cloud) {
            // 云端副本还是这首本地歌（身份、显示不变），只是地址换成云端的临时地址；不提示“换了版本”
            val ready = source.copy(song = outcome.song, availability = Availability.Playable)
            val updated = track.copy(sources = track.sources.map { if (it.providerId == LOCAL_SOURCE) ready else it })
            return AutoResolution(
                updated,
                Resolution.Ready(ready, outcome.stream.url, isPreview = outcome.stream.preview),
            )
        }
        val why = (outcome as? LocalPlayable.Platform)?.note?.ifBlank { null } ?: "这台设备上没有这个文件"
        val reason = when (outcome) {
            is LocalPlayable.Unavailable -> outcome.reason
            // 匹配到的平台版本自己也放不了（会员、下架），而且别的平台也没找到：两件事都说清楚
            is LocalPlayable.Platform -> "$why，匹配到的${providerName(outcome.song.source)}版本也放不了"
            else -> why
        }
        val failed = AutoResolution(
            track,
            Resolution.None(listOf(Attempt(source.copy(availability = Availability.Unavailable), reason))),
        )
        val exclude = excludeProviders + LOCAL_SOURCE
        suspend fun tryPlatform(song: Song, score: Float, method: MatchMethod): AutoResolution? {
            val providerId = song.source
            val withPlatform = TrackMatcher.withSource(
                track,
                TrackSource(providerId, providerName(providerId), song, matchScore = score, matchMethod = method),
            )
            val platformOnly = withPlatform.copy(sources = withPlatform.sources.filter { it.providerId != LOCAL_SOURCE })
            val resolution = resolver.resolve(platformOnly, null, exclude, resolver.buildPolicy(platformOnly, null))
            if (resolution !is Resolution.Ready) return null
            return AutoResolution(withPlatform, resolution)
        }
        // 匹配到的那个平台放不了（会员、下架）时，和没匹配过的歌一样去其它平台找同一首
        val searchOthers = when (outcome) {
            is LocalPlayable.Platform -> {
                tryPlatform(outcome.song, outcome.confidence, MatchMethod.Manual)?.let { return it }
                true
            }
            is LocalPlayable.Unavailable -> outcome.fallbackAllowed && outcome.searchable
            else -> false
        }
        if (searchOthers) {
            val tried = (outcome as? LocalPlayable.Platform)?.song?.source
            // 有匹配时拿匹配到的那首（平台上的歌名歌手）去别的平台找同一首：本地歌的标题常常只是文件名，
            // 拿它搜不准。同步来的占位匹配歌名就是歌单里那个，和本地歌一样，照旧用本地歌
            val reference = (outcome as? LocalPlayable.Platform)?.song
                ?.takeUnless { it.extra[LocalLibrary.EXTRA_SYNCED_MATCH] == "1" || it.name.isBlank() }
                ?: source.song
            for (providerId in autoMatchProviders(exclude + listOfNotNull(tried))) {
                val result = withTimeoutOrNull(AUTO_MATCH_TIMEOUT_MS) {
                    runCatching { matchJob.matchOne(reference, providerId) }.getOrNull()
                } ?: continue
                val song = result.song ?: continue
                tryPlatform(song, result.score, result.method)?.let { return it }
            }
        }
        return failed
    }

    private fun autoMatchProviders(exclude: Set<String>): List<String> {
        val searchable = base.value.providers.filter { it.search }.map { it.id }
        if (searchable.isEmpty()) return emptyList()
        val aggregation = settingsState.value.aggregation
        val enabled = aggregation.enabledOrDefault(searchable).filter { it in searchable }
        return aggregation.priorityFor(enabled).filterNot { it in exclude }
    }

    private fun providerName(id: String): String =
        base.value.providers.find { it.id == id }?.name ?: when (id) {
            "netease" -> "网易云音乐"
            "qq" -> "QQ 音乐"
            "kugou" -> "酷狗音乐"
            "kuwo" -> "酷我音乐"
            "migu" -> "咪咕音乐"
            "apple" -> "Apple Music"
            "soda" -> "汽水音乐"
            "bilibili" -> "Bilibili"
            "local" -> "本地"
            LxPlatform.PROVIDER_ID -> LxPlatform.PROVIDER_NAME
            else -> id
        }

    private fun rememberCanonical(track: CanonicalTrack) {
        // 漫游 id 只用于区分队列项；入库会按来源曲目键覆盖已有的跨平台关联。
        if (track.id.startsWith(AGGREGATE_QUEUE_ID_PREFIX)) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                aggregateDao.saveTrack(
                    CanonicalTrackEntity(
                        id = track.id,
                        title = track.title,
                        artists = track.artists.joinToString(" / "),
                        album = track.album,
                        durationSec = track.durationSec,
                        version = track.version.name,
                        cover = track.cover,
                        confidence = track.confidence,
                        updatedAt = System.currentTimeMillis(),
                    )
                )
                aggregateDao.saveSources(
                    track.sources.map { source ->
                        CanonicalSourceEntity(
                            sourceKey = source.song.key,
                            canonicalId = track.id,
                            providerId = source.providerId,
                            // 取流地址不落库：短时效签名地址，下次多半已过期，见 Song.forStorage
                            payload = json.encodeToString(source.song.forStorage()),
                            matchScore = source.matchScore,
                            matchMethod = source.matchMethod.name,
                            availability = availabilityOf(source, cookieFor(source.providerId)).name,
                            isPreview = source.isPreview,
                            checkedAt = System.currentTimeMillis(),
                        )
                    }
                )
            }
        }
    }

    private fun cookieFor(providerId: String) =
        settingsState.value.cookies[providerId.ifBlank { settingsState.value.provider }].orEmpty()

    private suspend fun remember(bucket: String, song: Song) =
        app.database.dao().save(SavedSong(song.key, bucket, json.encodeToString(song.forStorage()), System.currentTimeMillis()))

    private fun mediaItem(song: Song): MediaItem {
        // Apple 整曲开头那段用的是另一把 key，Provider 单独成了一份清单；地址搭在
        // mediaMetadata.extras 上送到播放侧（tag 过不了 MediaSession 的序列化）
        val introUrl = song.extra[AppleWidevineDrmCallback.EXTRA_DRM_INTRO_URL].orEmpty()
        // 时长也带上：在线 Progressive 流常常没有 Content-Length，播放器自己给的时长是未知的，
        // 交叉淡化要靠它算“还差几秒”
        val extras = android.os.Bundle().apply {
            putLong(MEDIA_EXTRA_DURATION_MS, song.duration * 1000L)
            // 同一张专辑连着放时不叠：按「来源:专辑 id」比，别的平台同号的专辑不算
            if (song.albumId.isNotBlank()) putString(MEDIA_EXTRA_ALBUM_KEY, "${song.source}:${song.albumId}")
            // 轨号、碟号：同一张专辑只有「下一轨」才无缝接（Apple Music 的判据），没有轨号的来源退回只看专辑
            albumTrackNumber(song.extra, "track", "track_number")?.let { putInt(MEDIA_EXTRA_TRACK, it) }
            albumTrackNumber(song.extra, "disc", "disc_number")?.let { putInt(MEDIA_EXTRA_DISC, it) }
            if (introUrl.isNotBlank()) putString(AppleWidevineDrmCallback.EXTRA_DRM_INTRO_URL, introUrl)
        }
        val builder = MediaItem.Builder().setMediaId(song.key).setUri(song.url).setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(song.title)
                .setArtist(song.displayArtist)
                .setAlbumTitle(song.album)
                .setArtworkUri(song.cover.takeIf { it.isNotBlank() }?.let(Uri::parse))
                .setExtras(extras)
                .build()
        )
        // Apple Music 整曲是 Widevine 加密的 HLS。adamId 和 PSSH 由 AppleProvider.playableStream
        // 取流后写进 Song.extra，这里把它们搭在 licenseUri 上送给 AppleWidevineDrmCallback
        // ——那个 query 不是真的请求地址，真正的端点在回调里。
        val pssh = song.extra[AppleWidevineDrmCallback.EXTRA_DRM_PSSH].orEmpty()
        val scheme = song.extra[AppleWidevineDrmCallback.EXTRA_DRM_SCHEME].orEmpty()
        if (scheme == AppleWidevineDrmCallback.DRM_SCHEME_WIDEVINE && pssh.isNotBlank()) {
            AppLog.i(
                "MediaItem",
                "挂 DRM ${song.name} adamId=${song.extra[AppleWidevineDrmCallback.EXTRA_DRM_ADAM_ID]} pssh=${pssh.length}B",
            )
            builder.setDrmConfiguration(
                MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
                    .setLicenseUri(
                        AppleWidevineDrmCallback.licenseUri(
                            adamId = song.extra[AppleWidevineDrmCallback.EXTRA_DRM_ADAM_ID]?.takeIf { it.isNotBlank() } ?: song.id,
                            pssh = pssh,
                        ),
                    )
                    // 清单里有两把 key（默认 key 保开头 30s 左右、轮换 key 保正片），
                    // 播放器过界时要能同时持有两个 CDM 会话
                    .setMultiSession(true)
                    .build(),
            )
        } else if (song.extra[SpotifyWidevineDrmCallback.EXTRA_DRM_SPOTIFY_TRACK].orEmpty().isNotBlank()) {
            // Spotify 整曲：PSSH 在 HLS 清单的 EXT-X-KEY 里，Media3 自己解析；
            // 这里只把曲目 id 搭在 licenseUri 上，让 PlaybackService 选对授权回调。
            val trackId = song.extra[SpotifyWidevineDrmCallback.EXTRA_DRM_SPOTIFY_TRACK].orEmpty()
            AppLog.i("MediaItem", "挂 Spotify Widevine ${song.name} track=$trackId")
            builder.setDrmConfiguration(
                MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
                    .setLicenseUri(SpotifyWidevineDrmCallback.licenseUri(trackId))
                    .setMultiSession(true)
                    .build(),
            )
        } else if (song.source == "apple" && song.url.contains(".m3u8", ignoreCase = true)) {
            // 整曲清单却没有 DRM 三件套，放出去必然解不开。这条路以前是哑的——日志里只看到
            // "整曲就绪"，然后播放没动静，中间发生了什么完全看不出来。
            AppLog.w(
                "MediaItem",
                "Apple 整曲清单没挂上 DRM: scheme='$scheme' pssh=${pssh.length}B extra=${song.extra.keys}",
            )
        }
        return builder.build()
    }

    private fun formatPosition(position: Long): String =
        String.format(Locale.ROOT, "%02d:%02d", position / 60_000, (position / 1000) % 60)

    private val playerListener = object : Player.Listener {
        // 队列里还没解析的歌（空地址）的解析任务；同一首只解析一次
        private var resolving: Job? = null
        private var resolvingIndex = -1
        private var resolvingQueueId = -1

        // 连续跳过的放不了的歌数，整个队列都试过一遍就停下；跳过时的提示要留到下一首解析完
        private var unplayableSkips = 0
        private var skipNotice: String? = null

        // 换上地址后又收到空地址留下的“文件不存在”时只重新准备一次，避免真坏的地址来回重试
        private var staleErrorRetried = -1

        // 直播断流重连：同一个台短时间内最多两次，再失败就停下留提示
        private var liveRetryKey = ""
        private var liveRetryCount = 0
        private var liveRetryAt = 0L

        private fun allowLiveRetry(key: String): Boolean {
            val now = SystemClock.elapsedRealtime()
            if (key != liveRetryKey || now - liveRetryAt > LIVE_RETRY_WINDOW_MS) {
                liveRetryKey = key
                liveRetryCount = 0
            }
            liveRetryAt = now
            return liveRetryCount++ < MAX_LIVE_RETRIES
        }

        /**
         * 记录这次暂停是不是用户自己要的：只有被系统打断（抢焦点、输出切换）的才在回到前台时接着放。
         * 用户按的暂停（界面、通知栏、遥控器、组件）、睡眠定时、队列播完都不接。
         */
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady) {
                interruptedBySystem = false
                // 用户自己按的播放：断流重连的次数重新算
                liveRetryCount = 0
                return
            }
            // 离开应用时的自动暂停：账在 onAppBackgrounded 里已经记了，别当成用户按的暂停清掉
            if (autoPauseInFlight) {
                autoPauseInFlight = false
                return
            }
            interruptedBySystem = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) resumeAfterLeaveFocusRace()
        }

        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            val transitionIndex = controller?.currentMediaItemIndex ?: -1
            val now = SystemClock.elapsedRealtime()
            val replacement = qualityReplacement?.takeIf { it.expiresAt >= now }
            if (qualityReplacement != null && replacement == null) qualityReplacement = null
            if (replacement != null && reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
                replacement.queueId == base.value.queueId && replacement.index == transitionIndex && replacement.mediaId == item?.mediaId
            ) {
                qualityReplacement = null
                staleErrorRetried = -1
                return
            }
            val picker = base.value.qualityPicker
            if (picker.mediaId.isNotBlank() && (item?.mediaId != picker.mediaId || transitionIndex != picker.index)) {
                resetQualitySession()
            }
            // 交叉淡化换主播放器时控制器报的是 REPEAT，实际是自然播完：按换主前记下的那首认出来
            val crossfaded = CrossfadeHandoff.consume(base.value.current?.key)
            val effectiveReason =
                if (crossfaded && reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                    Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
                } else {
                    reason
                }
            AppLog.d("Player", "换歌 reason=$reason${if (crossfaded) "(交叉淡化)" else ""} index=${controller?.currentMediaItemIndex}")
            // 上报要知道上一首是怎么结束的：自动接下一首是自然播完，换了队列是 change_queue。
            // base.value.current 此刻还是上一首（onEvents 之后才更新），正好是要结束的那首
            val finishedBy = when (effectiveReason) {
                Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> PlayEndReason.Finished
                Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED -> PlayEndReason.ChangeQueue
                else -> null
            }
            if (finishedBy != null) {
                base.value.current?.let { PlayReportHub.userAction(it.source, finishedBy) }
            }
            // 统计要分清“自动接歌 / 单曲循环”和“用户点下一首”；同一首的音质替换 tracker 会忽略。
            item?.let {
                playStats.onTrackTransition(
                    it.mediaId,
                    effectiveReason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                        effectiveReason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT,
                )
            }
            val index = controller?.currentMediaItemIndex ?: return
            val song = base.value.queue.getOrNull(index) ?: return
            val track = base.value.canonicalQueue.getOrNull(index)
            aggregateActiveFeed?.let { feed ->
                if (item?.mediaId == song.key && song.extra[AggregateFeedMetadata.SESSION] == feed.id && track != null) {
                    feed.playedTrackIds += track.id
                }
            }
            val source = track?.let { resolvedSources[it.id] } ?: track?.sources?.find { it.song.key == song.key }
            base.value = base.value.copy(
                currentTrack = track,
                currentSource = source,
                // 预解析时的提示只在该曲真正切到前台时取用一次。
                playbackNotice = track?.id?.let(prefetchedNotices::remove) ?: base.value.playbackNotice,
            )
            staleErrorRetried = -1
            extendFeedIfNeeded(index)
            if (song.url.isNotBlank()) {
                skipNotice = null
                loadLyrics(song)
                return
            }
            if (track == null) return
            resolveQueueItem(index, track)
        }

        /**
         * 解析队列里还没有地址的这一首。播放器里它是空地址，切过来时多半已经因为打开 "" 报错停下，
         * 所以换上解析出的地址后要重新准备；解析不出来就提示原因并跳到下一首，不停在一首放不了的歌上。
         */
        private fun resolveQueueItem(index: Int, track: CanonicalTrack) {
            // 记下解析开始时的队列项与代次，避免旧解析结果改到新队列。
            val queueId = base.value.queueId
            if (resolvingIndex == index && resolvingQueueId == queueId && resolving?.isActive == true) return
            // 换了整份队列，旧队列那首还在解析就不用等了
            if (resolvingQueueId != queueId) resolving?.cancel()
            val queued = base.value.queue.getOrNull(index) ?: return
            resolvingIndex = index
            resolvingQueueId = queueId
            resolving = viewModelScope.launch {
                val local = localFileFor(track)
                if (local != null) {
                    val resolved = AggregateFeedMetadata.preserve(queued, local.first.song.copy(url = local.second))
                    controller?.replaceMediaItem(index, mediaItem(resolved))
                    prepareIfStopped()
                    resolvedSources[track.id] = local.first
                    base.value = base.value.copy(
                        queue = base.value.queue.mapIndexed { i, queued -> if (i == index) resolved else queued },
                        current = resolved,
                        currentSource = local.first,
                        playbackNotice = skipNotice.orEmpty(),
                    )
                    skipNotice = null
                    remember("history", historySong(resolved))
                    loadLyrics(resolved)
                    return@launch
                }
                val pinned = pinnedProviders[track.id]
                val result = resolvePlayable(track, pinned)
                val resolution = result.resolution as? Resolution.Ready
                if (resolution == null) {
                    // 解析期间换了整份队列：skipUnplayable 只认下标，会把新队列同一位置的歌跳掉
                    if (base.value.queueId != queueId) return@launch
                    skipUnplayable(index, track.title, noSourceMessage(result.track, result.resolution))
                    return@launch
                }
                // 队列代次或播放位置变了，旧解析结果就不能再覆盖当前队列。
                val at = queueIndexOf(track, index)
                val currentIndex = controller?.currentMediaItemIndex ?: return@launch
                if (base.value.queueId != queueId || currentIndex != at || at < 0) return@launch
                val resolved = AggregateFeedMetadata.preserve(queued, resolution.source.song.copy(url = resolution.url))
                controller?.replaceMediaItem(at, mediaItem(resolved))
                AppLog.d("Player", "解析换入 index=$at 《${resolved.title}》${resolution.source.providerName}")
                prepareIfStopped()
                resolvedSources[result.track.id] = resolution.source
                base.value = base.value.copy(
                    queue = base.value.queue.mapIndexed { i, queued -> if (i == at) resolved else queued },
                    canonicalQueue = base.value.canonicalQueue.mapIndexed { i, queued -> if (i == at) result.track else queued },
                    current = resolved,
                    currentTrack = result.track,
                    currentSource = resolution.source,
                    playbackNotice = resolvedPlaybackNotice(
                        skipped = skipNotice,
                        isPreview = resolution.isPreview,
                        selectedSourceFallback = if (pinned != null && resolution.source.providerId != pinned) {
                            "所选平台不可用，已切换到${resolution.source.providerName}"
                        } else {
                            null
                        },
                    ),
                )
                skipNotice = null
                rememberCanonical(result.track)
                remember("history", historySong(resolved))
                loadLyrics(resolved)
            }
        }

        /**
         * 听歌模式是服务端实时生成的流，队列快放完时在尾部续一批。
         * 续取失败就让队列自然结束，不弹错——用户下次点模式会重新开始。
         */
        private fun extendFeedIfNeeded(index: Int) {
            if (aggregateActiveFeed != null) {
                controller?.let { maybeExtendAggregateFeed(it, index) }
                return
            }
            val feed = activeFeed ?: return
            val queue = base.value.queue
            // 只有当前这首确实是这个流里的，才继续续；用户换成别的队列就停
            if (queue.getOrNull(index)?.extra?.get(FEED_MARK) != feed.mode.id) return
            if (queue.size - index > FEED_EXTEND_THRESHOLD || feed.appending) return
            feed.appending = true
            publishFeed()
            viewModelScope.launch {
                val more = runCatching {
                    app.repository.listeningModeSongs(feed.providerId, feed.cookie, feed.mode)
                }.getOrElse {
                    feed.appending = false
                    publishFeed()
                    return@launch
                }
                feed.appending = false
                publishFeed()
                if (activeFeed !== feed) return@launch
                val known = base.value.queue.map { it.key }.toSet()
                val fresh = more.filter { it.key !in known }
                if (fresh.isEmpty()) return@launch
                val player = controller ?: return@launch
                val marked = fresh.map { it.copy(extra = it.extra + (FEED_MARK to feed.mode.id)) }
                val tracks = marked.map { canonicalForSong(it) }
                val queued = tracks.map { preferredSong(it) }
                player.addMediaItems(queued.map(::mediaItem))
                base.value = base.value.copy(
                    queue = base.value.queue + queued,
                    canonicalQueue = base.value.canonicalQueue + tracks,
                )
            }
        }

        /** 播放器因为空地址报错停在 IDLE 时，换好地址后重新准备；playWhenReady 还在，准备好就接着放。 */
        private fun prepareIfStopped() {
            val player = controller ?: return
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
        }

        /**
         * 第 [index] 首解析不出来，或播放出错后换源也换不到能播的：还停在它上面就用播放提示说明原因并跳到下一首；
         * 没有下一首，或连着跳过了整个队列 / [MAX_UNPLAYABLE_SKIPS] 首（多半是断网或账号问题，再跳也是白跑），
         * 就暂停只留提示。用户已经切走时只提示，不再动播放器。
         */
        private fun skipUnplayable(index: Int, title: String, message: String) {
            AppLog.w("Player", "跳过《$title》：$message")
            val player = controller
            if (player == null || player.currentMediaItemIndex != index) {
                base.value = base.value.copy(playbackNotice = message)
                return
            }
            unplayableSkips++
            if (!player.hasNextMediaItem() || unplayableSkips >= minOf(base.value.queue.size, MAX_UNPLAYABLE_SKIPS)) {
                unplayableSkips = 0
                skipNotice = null
                player.pause()
                base.value = base.value.copy(playbackNotice = message)
                return
            }
            val notice = "已跳过《$title》：$message"
            skipNotice = notice
            base.value = base.value.copy(playbackNotice = notice)
            player.seekToNextMediaItem()
            // 下一首已经有地址就直接重新准备；还是空地址的等它切歌解析完再准备，不让播放器再去打开 ""
            if (base.value.queue.getOrNull(player.currentMediaItemIndex)?.url?.isNotBlank() == true) prepareIfStopped()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            // 放起来了就把这一轮的排除记录清掉，下次出错重新从所有源里挑
            if (playbackState == Player.STATE_READY) {
                base.value.currentTrack?.id?.let(failoverExcluded::remove)
                base.value.current?.key?.let(LxSources::clearPlaybackFailures)
                // 连续跳过只在真的放出声音后才清零：能解析出地址、格式却放不了的歌不能把计数重置掉
                unplayableSkips = 0
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // 失败原因必须进日志：DRM 会话这类错误只在 onPlayerError 里露头，UI 提示之外没人看得见。
            // 之前这里一条不打，整曲播放失败时只能看到"整曲就绪"然后每隔 11 秒自动跳下一首。
            val errorIndex = controller?.currentMediaItemIndex ?: -1
            AppLog.e(
                "Player",
                "播放错误 ${error.errorCodeName}(${error.errorCode}) 《${base.value.queue.getOrNull(errorIndex)?.name.orEmpty()}》: " +
                    "${error.message?.take(160)} ← ${error.cause?.javaClass?.simpleName}: ${error.cause?.message?.take(120)}",
            )
            if (handleQualityPlaybackError()) return
            if (failoverInProgress) return
            resetQualitySession()
            val index = controller?.currentMediaItemIndex ?: return
            val track = base.value.canonicalQueue.getOrNull(index) ?: return
            // 还没解析的歌在播放器里是空地址，打开 "" 只会报“文件不存在”：这不是音源坏了，不能走换源、把它的音源排除掉。
            // 正在解析就等它（解析完会重新准备）；没在解析（比如停在这首上又按了播放）就重新解析。
            // 解析恰好赶在这个报错之前换好了地址（地址缓存命中）时，报错来自换掉的空地址，重新准备一次即可
            val queued = base.value.queue.getOrNull(index)
            if (queued != null && queued.url.isBlank()) {
                resolveQueueItem(index, track)
                return
            }
            if (queued != null && queued.url.startsWith("http") && staleErrorRetried != index &&
                error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
            ) {
                staleErrorRetried = index
                controller?.prepare()
                return
            }
            val failedSource = base.value.currentSource ?: track.sources.find { it.song.key == base.value.current?.key }
            // 直播断流：别的平台没有这个台，换源没有意义；先按原台重签地址重连，短时间内连不上就停下提示。
            // HLS 清单每十秒重拉一次，网络抖动、清单刷新失败都会走到这里。
            // isLive 依赖 Song.extra；队列被重建过、extra 掉了时按云听的 m3u8 兜底认出来
            val live = queued?.isLive == true ||
                (failedSource?.providerId == YUNTING_SOURCE && queued?.ext == "m3u8")
            // 汽水在线解密（边下边解）失败：不要换源，标记后让汽水自己改走整首下载重试。
            // 整首下载再失败就会走下面的正常换源（那时地址已变成 soda-* 明文缓存，不再是 soda-stream-*）。
            val sodaStreamFailed = queued?.url?.contains("/soda/soda-stream-") == true &&
                (failedSource?.providerId == SODA_SOURCE || track.sources.any { it.providerId == SODA_SOURCE })
            if (sodaStreamFailed) {
                val trackId = queued?.extra?.get("track_id").orEmpty().ifBlank { queued?.id.orEmpty() }
                SodaStreaming.markFailed(trackId)
                AppLog.w("Player", "汽水在线解密失败，改整首下载重试 track=$trackId")
            }
            AppLog.i(
                "Player",
                "错误分流：live=$live provider=${failedSource?.providerId ?: "无"} ext=${queued?.ext.orEmpty()}",
            )
            if (live) {
                val song = queued ?: return
                if (!allowLiveRetry(song.key)) {
                    controller?.pause()
                    base.value = base.value.copy(playbackNotice = "直播中断，点播放重新连接")
                    return
                }
                base.value = base.value.copy(playbackNotice = "直播中断，正在重连…")
            }
            val position = controller?.currentPosition ?: 0L
            // 换源要等解析（开着洛雪能拖几十秒）：期间换了整份队列，结果按下标落下去会改到新队列的歌
            val failoverQueueId = base.value.queueId
            failoverInProgress = true
            failoverJob = viewModelScope.launch {
                val local = localFileFor(track)
                // 坏的就是这个本机文件（下载的 file://、本地音乐的 content://）时别再换回它，交给下面换源，免得原地循环
                if (local != null && local.second != queued?.url) {
                    val player = controller
                    if (player != null) {
                        val resolved = AggregateFeedMetadata.preserve(queued ?: local.first.song, local.first.song.copy(url = local.second))
                        player.replaceMediaItem(index, mediaItem(resolved))
                        player.seekTo(position)
                        player.play()
                        resolvedSources[track.id] = local.first
                        base.value = base.value.copy(
                            queue = base.value.queue.mapIndexed { i, queued -> if (i == index) resolved else queued },
                            current = resolved,
                            currentSource = local.first,
                            playbackNotice = "",
                        )
                        loadLyrics(resolved)
                        failoverInProgress = false
                        return@launch
                    }
                }
                failedSource?.let { resolver.invalidate(it) }
                val customFailed = failedSource?.song?.extra?.containsKey("lx_source_id") == true
                if (customFailed) LxSources.reportPlaybackFailure(failedSource.song)
                // 排除集要跨重试累积：只排除上一次失败的那个源，两个源会互相顶替、来回切个不停
                // （真机上 DRM 每轮都失败，就一直在「排除 apple」「排除 netease」之间打转）。
                val excluded = if (live || sodaStreamFailed) {
                    emptySet()
                } else {
                    failoverExcluded.getOrPut(track.id) { mutableSetOf() }
                        .apply { if (!customFailed) failedSource?.providerId?.let(::add) }
                        .toSet()
                }
                AppLog.w(
                    "Player",
                    if (live) "直播断流，重连《${track.title}》"
                    else "换源重试《${track.title}》：排除 ${excluded.joinToString(",").ifBlank { failedSource?.providerId ?: "无" }}",
                )
                val result = if (live || sodaStreamFailed) {
                    resolvePlayable(track, pinnedProvider = failedSource?.providerId ?: SODA_SOURCE)
                } else {
                    resolvePlayable(track, null, excluded)
                }
                if (base.value.queueId != failoverQueueId) {
                    failoverInProgress = false
                    return@launch
                }
                val resolution = result.resolution as? Resolution.Ready
                if (resolution != null) {
                    val player = controller
                    val at = queueIndexOf(track, index)
                    if (player == null || at < 0) {
                        failoverInProgress = false
                        return@launch
                    }
                    val resolved = AggregateFeedMetadata.preserve(base.value.queue[at], resolution.source.song.copy(url = resolution.url))
                    player.replaceMediaItem(at, mediaItem(resolved))
                    // 直播没有可续的位置，重连后从直播点接着放
                    if (!live) player.seekTo(position)
                    player.play()
                    val selectedProvider = pinnedProviders[track.id]
                    if (selectedProvider == failedSource?.providerId) {
                        pinnedProviders[track.id] = resolution.source.providerId
                    }
                    resolvedSources[result.track.id] = resolution.source
                    base.value = base.value.copy(
                        queue = base.value.queue.mapIndexed { i, queued -> if (i == at) resolved else queued },
                        canonicalQueue = base.value.canonicalQueue.mapIndexed { i, queued -> if (i == at) result.track else queued },
                        current = resolved,
                        currentTrack = result.track,
                        currentSource = resolution.source,
                        playbackNotice = resolvedPlaybackNotice(
                            isPreview = resolution.isPreview,
                            selectedSourceFallback = if (selectedProvider != null && selectedProvider != resolution.source.providerId) {
                                "所选平台不可用，已切换到${resolution.source.providerName}"
                            } else {
                                null
                            },
                        ),
                    )
                    rememberCanonical(result.track)
                    loadLyrics(resolved)
                } else {
                    val message = formatErrorMessage(error) ?: noSourceMessage(result.track, result.resolution)
                    failoverInProgress = false
                    if (live) {
                        controller?.pause()
                        base.value = base.value.copy(playbackNotice = message)
                    } else {
                        // 所有平台都换不到能播的（典型是格式不支持）：和解析失败一样跳到下一首，别停在这一首上不动
                        skipUnplayable(index, track.title, message)
                    }
                    return@launch
                }
                failoverInProgress = false
            }
        }

        /** 播放器报的是容器/解码器不认识的格式时，提示比“都没有返回可播放地址”更准确；其它错误返回 null。 */
        private fun formatErrorMessage(error: PlaybackException): String? = when (error.errorCode) {
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            -> "当前设备不支持这首歌的格式"
            else -> null
        }

        override fun onEvents(player: Player, events: Player.Events) {
            // 从磁盘接上的队列还没装进播放器：播放器是空的，进度和时长都以存下来的为准
            val sleeping = dormant != null && player.mediaItemCount == 0
            val previous = base.value.current
            // 仅重排时间线不等于切歌：会话确认前控制器的临时位置可能指向相邻曲目。
            val reordered = previous != null && events.contains(Player.EVENT_TIMELINE_CHANGED) &&
                !events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)
            val song = if (sleeping || reordered) null else queueSongFor(player)
            val rawDuration = player.duration
            val duration = when {
                sleeping -> base.value.duration
                // 还没准备好（空地址、刚切过来）时播放器给不出时长：同一首保留原值，换了歌先用歌曲信息里的
                rawDuration == C.TIME_UNSET -> if (song == null || song.key == previous?.key) base.value.duration else song.duration * 1000L
                else -> rawDuration.coerceAtLeast(0)
            }
            if (!sleeping && events.containsAny(
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                )
            ) {
                progressJumpAllowed = true
                anchor.value = PositionAnchor(
                    song?.key ?: previous?.key.orEmpty(), player.currentPosition.coerceAtLeast(0),
                    SystemClock.elapsedRealtime(), player.playbackParameters.speed,
                )
                persistCursor()
            }
            base.value = base.value.copy(
                current = song ?: base.value.current,
                playing = player.isPlaying,
                duration = duration,
                shuffle = player.shuffleModeEnabled,
                repeat = player.repeatMode.toRepeatMode(),
            )
        }
    }

    private fun startProgress() {
        progressJob = viewModelScope.launch {
            var ticks = 0
            var mismatchTicks = 0
            while (true) {
                controller?.let {
                    // 从磁盘接上、还没装进播放器的队列：进度停在存下来的位置
                    if (dormant != null && it.mediaItemCount == 0) return@let
                    val key = base.value.current?.key.orEmpty()
                    // 播放器已经换到下一首、current 还是上一首（换歌回调之后 onEvents 才更新）：这几拍读到的是新歌的进度，
                    // 配着上一首的歌词会把歌词拉回开头再换走。进度停在上一拍等歌换过来，最多等 MISMATCH_HOLD_TICKS 拍
                    val itemKey = it.currentMediaItem?.mediaId.orEmpty()
                    if (itemKey.isNotEmpty() && key.isNotEmpty() && itemKey != key && mismatchTicks < MISMATCH_HOLD_TICKS) {
                        mismatchTicks++
                        return@let
                    }
                    mismatchTicks = 0
                    val raw = it.currentPosition.coerceAtLeast(0)
                    val now = SystemClock.elapsedRealtime()
                    val clock = progressClock
                    // MediaController 的进度要等会话推送（最长约 3 秒）才刷新，不能直接当刻度用：
                    // 自己的锚点按 elapsedRealtime 往前推，只在跳转、切歌、暂停和真正漂移时重新对齐。
                    // raw 没变说明只是还没推新值，不能拿它把外推的进度拉回去。
                    val fresh = raw != lastProgressRaw
                    lastProgressRaw = raw
                    val anchored = progressJumpAllowed || key != clock.key || !it.isPlaying ||
                        clock.key.isEmpty() || (fresh && raw > clock.positionAt(now) + POSITION_RESYNC_MS)
                    val position = if (anchored) raw else clock.positionAt(now)
                    if (anchored) {
                        val speed = it.playbackParameters.speed
                        progressClock = ProgressClock(key, raw, now, it.isPlaying, speed)
                        // 界面校准漂移时，浮窗也用同一曲目位置；暂停时不反复发布相同锚点。
                        val old = anchor.value
                        if (it.isPlaying || old.key != key || old.positionMs != raw || old.speed != speed) {
                            anchor.value = PositionAnchor(key, raw, now, speed)
                        }
                    }
                    progressJumpAllowed = false
                    val duration = it.duration
                    val bounded = if (duration != C.TIME_UNSET && duration > 0) position.coerceAtMost(duration) else position
                    // 在线 Progressive 流没有 Content-Length 时播放器给不出时长，用歌曲信息里的时长算还差几秒
                    val effectiveDuration = if (duration != C.TIME_UNSET && duration > 0) duration else base.value.duration
                    if (it.isPlaying) {
                        maybeAutoSaveWhileListening(bounded, effectiveDuration)
                        maybePrefetchNextForCrossfade(it, bounded, effectiveDuration)
                        if (aggregateActiveFeed != null && ticks % 10 == 0) {
                            val index = it.currentMediaItemIndex
                            if (itemKey == base.value.queue.getOrNull(index)?.key) maybeExtendAggregateFeed(it, index)
                        }
                    }
                    _position.value = bounded
                    syncNotificationLyrics(bounded)
                    if (duration != C.TIME_UNSET && base.value.duration != duration.coerceAtLeast(0)) {
                        base.value = base.value.copy(duration = duration.coerceAtLeast(0))
                    }
                    // 播放中每 10 秒存一次位置：进程被杀后组件和继续播放从这里接上
                    if (it.isPlaying && ++ticks % CURSOR_SAVE_TICKS == 0) persistCursor()
                    // 播放上报喂一帧：平台据此判断该发什么（见 PlayReportHub）
                    val reported = base.value.current
                    if (reported != null && reported.source.isNotEmpty()) {
                        PlayReportHub.frame(
                            reported.source,
                            PlayFrame(
                                trackId = reported.id,
                                playing = it.isPlaying,
                                positionMs = bounded,
                                // 时长没就绪时给 0，上报侧会等有值了再算播放比例
                                durationMs = if (duration == C.TIME_UNSET) 0L else duration.coerceAtLeast(0),
                                finished = it.playbackState == Player.STATE_ENDED,
                                extra = reported.extra,
                            ),
                        )
                        playStats.onFrame(
                            song = reported,
                            playing = it.isPlaying,
                            positionMs = bounded,
                            durationMs = effectiveDuration.coerceAtLeast(0),
                            elapsedRealtime = now,
                            ended = it.playbackState == Player.STATE_ENDED,
                        )
                    }
                    // 听歌时长喂给福利中心：只算真正播出来的部分；直播没有时长，不参与计时
                    if (base.value.current?.isLive != true) {
                        accumulateListenTime(it.isPlaying, base.value.current?.key.orEmpty(), bounded)
                    }
                }
                delay(PROGRESS_TICK_MS)
            }
        }
    }

    /**
     * 打开「切歌过渡」就提前把下一首的地址解析出来：队列里除当前这首以外通常还是空地址，
     * 等切过去才解析就来不及了，播放器也没法把下一首预载进缓冲。
     * 选了「不过渡」也照样解析、预载，只是不叠——整首放完由播放器直接切。
     * 只补地址、不动播放器状态；解析失败就这一首放弃，下一首再试。
     */
    private fun maybePrefetchNextForCrossfade(player: Player, position: Long, duration: Long) {
        if (!settingsState.value.crossfadeEnabled || player.repeatMode == Player.REPEAT_MODE_ONE) return
        if (duration == C.TIME_UNSET || duration <= 0) return
        if (duration - position <= 0) return
        val queue = base.value.queue
        // 「不过渡」不用挑接法，节拍分析省掉；地址和歌词照样提前准备
        val analyzing = settingsState.value.crossfadeMode != com.github.mytv.music.data.CrossfadeMode.None.name
        val analyzeNow = analyzing && shouldAnalyzeForAutomix(position, duration)
        // 当前和下一首都到接歌前再分析，避免起播时两首同时整曲下载、解码抢缓冲资源。
        val current = queue.getOrNull(player.currentMediaItemIndex)
        if (analyzeNow && current != null && current.url.isNotBlank() && current.key != analysisCurrentRequested) {
            analysisCurrentRequested = current.key
            app.automixAnalyzer.request(current)
        }
        val nextIndex = player.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET || nextIndex == player.currentMediaItemIndex) return
        val song = queue.getOrNull(nextIndex) ?: return
        if (song.url.isNotBlank()) {
            // 地址已就绪时，进入分析窗口就直接请求；歌词仍提前缓存。
            if (analyzeNow && analysisRequested != song.key) {
                analysisRequested = song.key
                app.automixAnalyzer.request(song)
            }
            // 换页点比淡完早：下一首的歌词得先在缓存里
            prefetchLyrics(song)
            return
        }
        val track = base.value.canonicalQueue.getOrNull(nextIndex) ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (prefetchIndex == nextIndex && prefetchKey == track.id) {
            // 同一首还在解析：洛雪慢的时候要十几秒，别每 4 秒再叠一个并发请求；失败后再隔几秒重试
            if (prefetchJob?.isActive == true) return
            if (now - prefetchAt < PREFETCH_RETRY_MS) return
        }
        prefetchIndex = nextIndex
        prefetchKey = track.id
        prefetchAt = now
        // 聚合队列扩充会改写尾部，预解析结果要按队列代次和修订号失效。
        val queueId = base.value.queueId
        val revision = prefetchRevision.snapshot()
        AppLog.i("Crossfade", "提前解析下一首 index=$nextIndex ${track.title}")
        prefetchJob = viewModelScope.launch {
            val local = localFileFor(track)
            val playable: Song
            val resolvedSource: TrackSource
            var notice = ""
            var resolvedTrack = track
            if (local != null) {
                playable = local.first.song.copy(url = local.second)
                resolvedSource = local.first
            } else {
                val pinned = pinnedProviders[track.id]
                val result = resolvePlayable(track, pinned)
                val ready = result.resolution as? Resolution.Ready ?: return@launch
                playable = ready.source.song.copy(url = ready.url)
                resolvedSource = ready.source
                resolvedTrack = result.track
                // 预解析阶段只保留必要提示；自动匹配成功在切歌时不再弹浮层。
                notice = resolvedPlaybackNotice(
                    isPreview = ready.isPreview,
                    selectedSourceFallback = if (pinned != null && ready.source.providerId != pinned) {
                        "所选平台不可用，已切换到${ready.source.providerName}"
                    } else {
                        null
                    },
                )
            }
            currentCoroutineContext().ensureActive()
            val playerNow = controller ?: return@launch
            // 解析期间队列变了或已经切走：别把别的歌覆盖掉
            if (base.value.queueId != queueId || !prefetchRevision.isCurrent(revision)) return@launch
            if (playerNow.nextMediaItemIndex != nextIndex) return@launch
            if (base.value.queue.getOrNull(nextIndex)?.key != song.key) return@launch
            // 前台已经先解析出来了（手动切过去走的 resolveQueueItem）：别用这份旧结果覆盖
            if (base.value.queue.getOrNull(nextIndex)?.url?.isNotBlank() == true) return@launch
            val resolved = AggregateFeedMetadata.preserve(song, playable)
            resolvedSources[resolvedTrack.id] = resolvedSource
            prefetchedNotices[resolvedTrack.id] = notice
            playerNow.replaceMediaItem(nextIndex, mediaItem(resolved))
            AppLog.d("Crossfade", "预解析换入 index=$nextIndex 《${resolved.title}》${resolvedSource.providerName}")
            // 记下实际来源：后面播放 302 换源时要排除/上报的是真正在播的那个源（比如洛雪脚本），
            // 不是歌曲的原始平台；界面上的来源标签也靠它
            resolvedSources[resolvedTrack.id] = resolvedSource
            base.value = base.value.copy(
                queue = base.value.queue.mapIndexed { i, queued -> if (i == nextIndex) resolved else queued },
                canonicalQueue = base.value.canonicalQueue.mapIndexed { i, queued -> if (i == nextIndex) resolvedTrack else queued },
            )
            if (analyzeNow) {
                analysisRequested = resolved.key
                app.automixAnalyzer.request(resolved)
            }
            prefetchLyrics(resolved)
        }
    }

    /** 听歌计时的锚点：歌曲 key 到上次的进度；暂停、切歌时清空，停着的时间不算。 */
    private var listenAnchor: Pair<String, Long>? = null
    private var pendingListenMs = 0L

    private suspend fun accumulateListenTime(playing: Boolean, key: String, positionMs: Long) {
        if (!playing || key.isEmpty()) {
            listenAnchor = null
            flushListenTime()
            return
        }
        val anchor = listenAnchor
        // 单个 tick 最多认一会儿：往前拖进度条不会变成“听了很多”
        if (anchor != null && anchor.first == key) {
            val delta = positionMs - anchor.second
            if (delta in 1..LISTEN_DELTA_CAP_MS) pendingListenMs += delta
        }
        listenAnchor = key to positionMs
        if (pendingListenMs >= LISTEN_FLUSH_MS) flushListenTime()
    }

    private suspend fun flushListenTime() {
        val ms = pendingListenMs
        if (ms <= 0) return
        pendingListenMs = 0
        app.listenTasks.addListening(ms)
    }

    /** 刷新汽水「天天送会员」状态；没登录汽水时只回一个未登录态。 */
    fun refreshSodaWelfare() {
        val cookie = settingsState.value.cookies[SodaProvider.SODA_PROVIDER_ID].orEmpty()
        if (cookie.isBlank()) {
            _sodaWelfare.value = SodaWelfareUi(loading = false, loggedIn = false)
            return
        }
        sodaWelfareJob?.cancel()
        sodaWelfareJob = viewModelScope.launch {
            _sodaWelfare.value = _sodaWelfare.value.copy(loading = true, loggedIn = true)
            val result = runCatching { SodaWelfare.commerceInfo(cookie) }
            _sodaWelfare.value = result.fold(
                onSuccess = { info ->
                    SodaWelfareUi(
                        loading = false,
                        loggedIn = !info.notLoggedIn,
                        info = info,
                        error = if (info.ok || info.notLoggedIn) "" else info.statusMsg,
                    )
                },
                onFailure = { error ->
                    AppLog.w(
                        "Soda",
                        "天天送会员请求失败 cookie=${settingsState.value.cookies[SodaProvider.SODA_PROVIDER_ID].orEmpty().isNotBlank()}：" +
                            "${error.javaClass.simpleName}: ${error.message}",
                    )
                    SodaWelfareUi(loading = false, loggedIn = true, error = error.message.orEmpty())
                },
            )
        }
    }

    /** 领取已达标的免费 VIP；[onResult] 带服务端返回的提示。 */
    fun applySodaFreeVip(onResult: (SodaApplyFreeVipResult) -> Unit = {}) {
        val cookie = settingsState.value.cookies[SodaProvider.SODA_PROVIDER_ID].orEmpty()
        if (cookie.isBlank()) {
            onResult(SodaApplyFreeVipResult(false, "未登录汽水音乐"))
            return
        }
        viewModelScope.launch {
            _sodaWelfare.value = _sodaWelfare.value.copy(applying = true)
            val result = runCatching { SodaWelfare.applyFreeVip(cookie) }.getOrElse {
                AppLog.w("Soda", "领取免费 VIP 请求失败：${it.javaClass.simpleName}: ${it.message}")
                SodaApplyFreeVipResult(false, it.message.orEmpty())
            }
            _sodaWelfare.value = _sodaWelfare.value.copy(applying = false)
            if (result.success) refreshSodaWelfare()
            onResult(result)
        }
    }

    /** 刷新酷狗概念版「听歌领会员」状态；没登录酷狗时只回一个未登录态。 */
    fun refreshKugouWelfare() {
        val cookie = settingsState.value.cookies[KugouWelfare.KUGOU_PROVIDER_ID].orEmpty()
        if (cookie.isBlank()) {
            _kugouWelfare.value = KugouWelfareUi(loading = false, loggedIn = false)
            return
        }
        kugouWelfareJob?.cancel()
        kugouWelfareJob = viewModelScope.launch {
            _kugouWelfare.value = _kugouWelfare.value.copy(loading = true, loggedIn = true, error = "")
            val result = runCatching { KugouWelfare.status(cookie) }
            _kugouWelfare.value = result.fold(
                onSuccess = { info ->
                    KugouWelfareUi(
                        loading = false,
                        loggedIn = info.loggedIn,
                        info = info,
                        lastClaim = _kugouWelfare.value.lastClaim,
                        error = if (info.ok || !info.loggedIn) "" else info.statusMsg,
                    )
                },
                onFailure = { error ->
                    AppLog.w(
                        "Kugou",
                        "概念版听歌领会员请求失败：" +
                            "${error.javaClass.simpleName}: ${error.message}",
                    )
                    KugouWelfareUi(
                        loading = false,
                        loggedIn = true,
                        info = _kugouWelfare.value.info,
                        lastClaim = _kugouWelfare.value.lastClaim,
                        error = error.message.orEmpty(),
                    )
                },
            )
        }
    }

    /** 手动领一天的畅听 VIP（可选一起升级成概念版 VIP）；[onResult] 带服务端返回的提示。 */
    fun claimKugouDayVip(onResult: (KugouClaimOutcome) -> Unit = {}) {
        val cookie = settingsState.value.cookies[KugouWelfare.KUGOU_PROVIDER_ID].orEmpty()
        if (cookie.isBlank()) {
            onResult(KugouClaimOutcome(KugouRewardResult(message = "未登录酷狗音乐")))
            return
        }
        viewModelScope.launch {
            _kugouWelfare.value = _kugouWelfare.value.copy(claiming = true)
            val result = runCatching { KugouWelfare.claimAll(cookie) }.getOrElse {
                AppLog.w("Kugou", "概念版领会员请求失败：${it.javaClass.simpleName}: ${it.message}")
                KugouClaimOutcome(KugouRewardResult(message = it.message.orEmpty()))
            }
            _kugouWelfare.value = _kugouWelfare.value.copy(
                claiming = false,
                lastClaim = result.claim,
            )
            if (result.success || result.already) refreshKugouWelfare()
            onResult(result)
        }
    }

    /**
     * 启动时自动领一天：同一天只试一次（日期按北京时间，和服务端一致），
     * 开关在概念版页面里。领不到（风控 / 未登录 / 活动结束）就当天不再重试，
     * 用户手动点领取不受这个限制。
     */
    fun autoClaimKugouWelfareIfNeeded() {
        viewModelScope.launch {
            val settings = app.settings.state.first()
            if (!settings.kugouWelfareAuto) return@launch
            val today = KugouWelfare.beijingToday()
            if (settings.kugouWelfareLastClaimDate == today) return@launch
            val cookie = settings.cookies[KugouWelfare.KUGOU_PROVIDER_ID].orEmpty()
            if (cookie.isBlank()) return@launch
            // 先记日期：请求发出去了当天就不再来，失败留给用户手动补领
            app.settings.kugouWelfareLastClaimDate(today)
            AppLog.i("Kugou", "启动自动领取概念版听歌会员 $today")
            val result = runCatching { KugouWelfare.claimAll(cookie) }.getOrElse {
                AppLog.w("Kugou", "启动自动领取失败：${it.javaClass.simpleName}: ${it.message}")
                KugouClaimOutcome(KugouRewardResult(message = it.message.orEmpty()))
            }
            _kugouWelfare.value = _kugouWelfare.value.copy(lastClaim = result.claim)
            if (result.success || result.already) refreshKugouWelfare()
        }
    }

    /** 概念版页面里的自动领取开关。 */
    fun setKugouWelfareAuto(value: Boolean) {
        viewModelScope.launch { app.settings.kugouWelfareAuto(value) }
    }

    /** 播放进度的本地时钟；[positionAt] 按 elapsedRealtime 外推，不跟着会话推送的节奏跳。 */
    private data class ProgressClock(
        val key: String = "",
        val positionMs: Long = 0L,
        val at: Long = 0L,
        val playing: Boolean = false,
        val speed: Float = 1f,
    ) {
        fun positionAt(now: Long): Long =
            if (playing) projectPlaybackPosition(positionMs, at, now, speed) else positionMs
    }

    private var progressClock = ProgressClock()
    private var lastProgressRaw = -1L

    /** 跳转、切歌、播放/缓冲状态变化时允许进度倒退一次。 */
    private var progressJumpAllowed = true

    // ---------- 播放器连接、队列落盘、继续播放 ----------

    /** 连上播放服务。服务被系统回收、或从最近任务划掉停下后，下次要用播放器时（[awaitController]）再连。 */
    private fun connectController() {
        if (controller != null || controllerFuture != null) return
        val context = getApplication<Application>()
        val token = SessionToken(context, android.content.ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) = onControllerLost(controller)
            })
            .buildAsync()
        controllerFuture = future
        future.addListener({
            if (controllerFuture !== future) return@addListener
            controllerFuture = null
            val player = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = player
            progressClock = ProgressClock()
            lastProgressRaw = -1L
            progressJumpAllowed = true
            player.addListener(playerListener)
            if (progressJob?.isActive != true) startProgress()
            onControllerConnected(player)
            connected.value = player
        }, ContextCompat.getMainExecutor(context))
    }

    /** 等控制器连上；服务起不来时返回 null。 */
    suspend fun awaitController(timeoutMs: Long = CONTROLLER_TIMEOUT_MS): MediaController? {
        controller?.let { return it }
        connectController()
        return withTimeoutOrNull(timeoutMs) { connected.filterNotNull().first() }
    }

    private fun onControllerConnected(player: MediaController) {
        if (player.mediaItemCount > 0) {
            // 服务那边已经装好了队列（系统媒体控件的继续播放先到）：界面状态由 buildResumption 写好了
            dormant = null
            WidgetHub.authoritative.value = true
            syncModesFromPlayer(player)
            startPersistence()
            launchRestoreSettled = true
            resolveLaunchOverlay()
            return
        }
        if (restoreJob?.isActive == true) return
        // 空播放器没有任何后续事件，这里不主动同步的话界面会一直停在旧模式；
        // 有 dormant 时别覆盖——SavedCursor 里的模式要等 resumeDormant 装队列时再应用
        if (dormant == null) syncModesFromPlayer(player)
        restoreJob = viewModelScope.async { restoreDormant() }
    }

    private fun syncModesFromPlayer(player: MediaController) {
        base.update { it.copy(shuffle = player.shuffleModeEnabled, repeat = player.repeatMode.toRepeatMode()) }
    }

    /** 播放服务停了（被回收或出错）：队列转成 [dormant]，下次按播放时重新连上、从这里接着放。 */
    private fun onControllerLost(lost: MediaController) {
        if (controller !== lost) return
        val index = runCatching { lost.currentMediaItemIndex }.getOrDefault(-1)
        lost.removeListener(playerListener)
        controller = null
        connected.value = null
        flymeLyrics.detach()
        progressClock = ProgressClock()
        lastProgressRaw = -1L
        progressJumpAllowed = true
        // 播放器没了：没有可以接着放的东西，回前台也不自动开播
        interruptedBySystem = false
        autoPauseInFlight = false
        sleepQueue(index, _position.value)
    }

    /**
     * 从最近任务划掉、又没在播放时播放服务要停下：先放开控制器，不然服务一直被绑着停不掉。
     * 队列和位置留在 [dormant] 里，界面再打开、组件再按播放都从这里接上。
     */
    fun releasePlayer() {
        resetQualitySession()
        persistCursor()
        flymeLyrics.update(null)
        val player = controller ?: return
        sleepQueue(player.currentMediaItemIndex, player.currentPosition)
        interruptedBySystem = false
        autoPauseInFlight = false
        player.removeListener(playerListener)
        controller = null
        connected.value = null
        player.release()
    }

    private fun sleepQueue(index: Int, positionMs: Long) {
        val state = base.value
        val current = state.current ?: return
        if (dormant != null || state.queue.isEmpty()) return
        val at = if (state.queue.getOrNull(index)?.key == current.key) index else state.queue.indexOfFirst { it.key == current.key }
        val shape = NowPlayingShape.current.value.takeIf { it.songKey == current.key }?.shape?.name.orEmpty()
        dormant = SavedPlayback(
            songs = state.queue,
            cursor = SavedCursor(
                current.key,
                at.coerceAtLeast(0),
                positionMs.coerceAtLeast(0),
                state.duration,
                shape,
                shuffle = state.shuffle,
                repeat = state.repeat.name,
            ),
            origin = state.playbackOrigin,
        )
        base.update { it.copy(playing = false) }
        anchor.value = PositionAnchor(current.key, positionMs.coerceAtLeast(0), SystemClock.elapsedRealtime())
    }

    /** 进程刚起来：从磁盘接上上次的队列。只放进界面状态，不碰播放器。 */
    private suspend fun restoreDormant() {
        val queueId = base.value.queueId
        try {
            if (base.value.queue.isNotEmpty()) return
            // 先等设置读出来：音源的 Cookie 要用
            autoPlayLastOnDisk = app.settings.state.first().autoPlayLast
            val saved = app.queueStore.load() ?: return
            if (base.value.queue.isNotEmpty() || base.value.queueId != queueId || (controller?.mediaItemCount ?: 0) > 0) return
            applyDormant(saved)
        } finally {
            WidgetHub.authoritative.value = true
            startPersistence()
            launchRestoreSettled = true
            resolveLaunchOverlay()
        }
        maybeAutoPlayOnLaunch()
    }

    /** 启动恢复结束后按启动页设置盖上播放页 / 海报墙；队列是空的就留在首页。 */
    private fun resolveLaunchOverlay() {
        if (!launchRestoreSettled) return
        val overlay = launchOverlay ?: return
        launchOverlay = null
        when (overlay) {
            StartupPage.Player -> if (base.value.current != null) openPlayer(true)
            StartupPage.PosterWall -> if (base.value.queue.isNotEmpty()) openPosterWall()
            else -> Unit
        }
    }

    /** 全新启动、设置允许、队列已恢复：接着上次听的地方开播。恢复晚于界面启动时由这里补上。 */
    private fun maybeAutoPlayOnLaunch() {
        if (!autoPlayOnLaunch || !autoPlayLastOnDisk || autoPlayLaunchJob?.isActive == true) return
        val target = dormant
        if (target == null) {
            continueLiveQueueOnLaunch()
            return
        }
        autoPlayLaunchJob = viewModelScope.launch {
            runLaunchResumeAttempts(
                shouldContinue = { autoPlayOnLaunch && dormant === target },
                resume = { launchResume(fromLaunch = true).await() },
            )
            autoPlayOnLaunch = false
        }
    }

    /**
     * 进程还活着（上次退出时只是暂停，服务没停）：没有从磁盘接上的队列，上次那份还装在播放器里。
     * 从桌面图标重新打开也是「启动」，照设置接着放。以前这种情况直接跳过——进程被系统回收过就能自动放、
     * 没回收就不放，所以「启动时自动播放」时灵时不灵（issue #134）。
     */
    private fun continueLiveQueueOnLaunch() {
        if (!launchedFromLauncher || base.value.queue.isEmpty() || restoreJob?.isActive == true) return
        autoPlayLaunchJob = viewModelScope.launch {
            val player = awaitController()
            if (autoPlayOnLaunch && dormant == null && player != null && player.mediaItemCount > 0 && !player.playWhenReady) {
                if (!holdLaunchForTvBackground()) player.play()
            }
            autoPlayOnLaunch = false
        }
    }

    private fun applyDormant(saved: SavedPlayback) {
        dormant = saved
        val current = saved.current
        saved.cursor.shapeChoice?.let { NowPlayingShape.restore(current.key, it) }
        val tracks = saved.songs.map { song ->
            val track = canonicalForSong(song)
            // 漫游队列用独立 id 区分同录音，恢复时不能退化成共享规范 id。
            if (AggregateFeedMetadata.SESSION in song.extra) track.withAggregateQueueId(song) else track
        }
        val track = tracks.getOrNull(saved.index)
        base.update {
            it.copy(
                queue = saved.songs,
                canonicalQueue = tracks,
                queueId = it.queueId + 1,
                playbackOrigin = saved.origin,
                current = current,
                currentTrack = track,
                currentSource = track?.sources?.find { source -> source.song.key == current.key },
                duration = saved.cursor.durationMs.takeIf { duration -> duration > 0 } ?: current.duration * 1000L,
                playing = false,
                shuffle = saved.cursor.shuffle,
                repeat = saved.cursor.repeatMode,
            )
        }
        _position.value = saved.cursor.positionMs
        anchor.value = PositionAnchor(current.key, saved.cursor.positionMs, SystemClock.elapsedRealtime())
        loadLyrics(current)
        // 上次拨的是聚合推荐时，恢复会话本身，播到队尾仍会续歌。
        restoreAggregateFeedIfNeeded()
    }

    private var persistenceStarted = false

    /** 队列一变（停 1 秒再写）就落盘；位置由 [persistCursor] 在切歌、暂停和播放中每 10 秒写一次。 */
    private fun startPersistence() {
        if (persistenceStarted) return
        persistenceStarted = true
        viewModelScope.launch {
            base.map { it.queue to it.playbackOrigin }
                .distinctUntilChanged { old, new -> old.first === new.first && old.second == new.second }
                .debounce(QUEUE_SAVE_DEBOUNCE_MS)
                .collect { (queue, origin) ->
                    app.queueStore.saveQueue(queue, origin)
                    if (queue.isNotEmpty()) persistCursor()
                }
        }
    }

    private fun persistCursor() {
        if (!persistenceStarted) return
        val state = base.value
        val song = state.current ?: return
        if (state.queue.isEmpty()) return
        val sleeping = dormant
        val player = controller
        val (index, position) = when {
            sleeping != null -> sleeping.index to sleeping.cursor.positionMs
            player != null && player.mediaItemCount > 0 -> player.currentMediaItemIndex to player.currentPosition
            else -> return
        }
        val shape = NowPlayingShape.current.value.takeIf { it.songKey == song.key }?.shape?.name.orEmpty()
        val cursor = SavedCursor(
            song.key,
            index,
            position.coerceAtLeast(0),
            state.duration,
            shape,
            shuffle = state.shuffle,
            repeat = state.repeat.name,
        )
        viewModelScope.launch { app.queueStore.saveCursor(cursor) }
    }

    private var resumeJob: Deferred<Boolean>? = null
    private var resumeTarget: Triple<Int?, Long?, Boolean>? = null

    /**
     * 界面或组件上按播放 / 切歌，而播放器还是空的：把 [dormant] 解析好装进去开播。
     * 同一个目标连点只跑一次；目标变了（用户在解析途中又按了别的歌）就取消旧的、按新目标重来。
     */
    private fun launchResume(index: Int? = null, positionMs: Long? = null, fromLaunch: Boolean = false): Deferred<Boolean> {
        val target = Triple(index, positionMs, fromLaunch)
        val running = resumeJob?.takeIf { it.isActive }
        if (running != null && resumeTarget == target) return running
        running?.cancel()
        resumeTarget = target
        return viewModelScope.async {
            try {
                resumeDormant(index, positionMs, fromLaunch)
            } finally {
                if (resumeTarget === target) resumeTarget = null
            }
        }.also { resumeJob = it }
    }

    private suspend fun resumeDormant(index: Int?, positionMs: Long?, fromLaunch: Boolean): Boolean {
        val player = awaitController() ?: run {
            base.update { it.copy(playbackNotice = "暂时连不上播放器，请稍后再试") }
            return false
        }
        restoreJob?.await()
        val saved = dormant ?: return player.mediaItemCount > 0
        if (player.mediaItemCount > 0) {
            dormant = null
            if (fromLaunch && holdLaunchForTvBackground()) return true
            player.play()
            return true
        }
        val start = index ?: saved.index
        val items = resolveDormant(saved, start, positionMs ?: if (index == null) saved.cursor.positionMs else 0L)
            ?: return false
        if (player.mediaItemCount > 0) return true
        player.setMediaItems(items.mediaItems, items.startIndex, items.startPositionMs)
        // 休眠期间用户可能翻过随机 / 循环：以界面状态为准，装好队列后应用
        player.shuffleModeEnabled = base.value.shuffle
        player.repeatMode = base.value.repeat.toPlayerRepeatMode()
        player.prepare()
        if (fromLaunch && holdLaunchForTvBackground()) return true
        player.play()
        return true
    }

    private fun holdLaunchForTvBackground(): Boolean {
        val hold = shouldDeferTvBackgroundPlay(
            isTv = isTvLayout(),
            tvInBackground = tvLaunchIsBackgrounded(
                reportedBackground = tvInBackground,
                hasForegrounded = tvHasForegrounded,
                hasForegroundActivity = ForegroundActivity.get() != null,
            ),
            backgroundPlayEnabled = settingsState.value.tvBackgroundPlay,
            backgroundExitAllowed = allowBackgroundUntilForeground,
        )
        if (hold) interruptedBySystem = true
        return hold
    }

    /**
     * 系统媒体控件、蓝牙耳机的继续播放（[PlaybackService] 的 onPlaybackResumption）。播放器是空的，
     * 从 [dormant] 或磁盘取回队列；[forPlayback] 时把当前这首的地址解析好（解析不出来往后试几首）再交给播放器。
     */
    suspend fun buildResumption(forPlayback: Boolean): MediaSession.MediaItemsWithStartPosition? {
        restoreJob?.await()
        if (dormant == null && base.value.queue.isEmpty()) app.queueStore.load()?.let(::applyDormant)
        val saved = dormant ?: return null
        if (!forPlayback) {
            return MediaSession.MediaItemsWithStartPosition(saved.songs.map(::mediaItem), saved.index, saved.cursor.positionMs)
        }
        return resolveDormant(saved, saved.index, saved.cursor.positionMs)
    }

    /** 解析 [saved] 里第 [index] 首的地址；不行就往后试，最多 [RESUME_TRIES] 首、[RESUME_TIMEOUT_MS]。成功后队列转成在播。 */
    private suspend fun resolveDormant(
        saved: SavedPlayback,
        index: Int,
        positionMs: Long,
    ): MediaSession.MediaItemsWithStartPosition? {
        val songs = saved.songs
        if (songs.isEmpty()) return null
        val tracks = base.value.canonicalQueue.takeIf { it.size == songs.size && base.value.queue === songs }
            ?: songs.map(::canonicalForSong)
        val first = index.coerceIn(0, songs.lastIndex)
        var notice = ""
        val found = withTimeoutOrNull(RESUME_TIMEOUT_MS) {
            for (at in first..minOf(songs.lastIndex, first + RESUME_TRIES - 1)) {
                val track = tracks[at]
                val local = localFileFor(track)
                if (local != null) {
                    return@withTimeoutOrNull Resumed(at, track, local.first, local.first.song.copy(url = local.second))
                }
                val result = resolvePlayable(track, pinnedProviders[track.id])
                val ready = result.resolution as? Resolution.Ready
                if (ready != null) return@withTimeoutOrNull Resumed(at, result.track, ready.source, ready.source.song.copy(url = ready.url))
                notice = noSourceMessage(result.track, result.resolution)
            }
            null
        }
        if (found == null) {
            base.update { it.copy(playbackNotice = notice.ifBlank { "暂时连不上音源，稍后再试" }) }
            return null
        }
        // 解析期间用户在 App 里放了别的：这份队列已经不是当前的了
        if (dormant !== saved) return null
        // 恢复队列时保留聚合推荐元数据，预览提示和来源标签才能继续工作。
        val queue = tracks.mapIndexed { at, track ->
            AggregateFeedMetadata.preserve(songs[at], if (at == found.index) found.song else preferredSong(track))
        }
        val resumedSong = queue[found.index]
        val canonical = tracks.mapIndexed { i, track -> if (i == found.index) found.track else track }
        dormant = null
        resolvedSources.clear()
        prefetchedNotices.clear()
        resolvedSources[found.track.id] = found.source
        base.update {
            it.copy(
                queue = queue,
                canonicalQueue = canonical,
                current = resumedSong,
                currentTrack = found.track,
                currentSource = found.source,
                playbackNotice = if (found.index != first) "已跳过《${songs[first].title}》：$notice" else "",
                error = "",
            )
        }
        rememberCanonical(found.track)
        remember("history", historySong(resumedSong))
        if (base.value.lyricsKey != resumedSong.key) loadLyrics(resumedSong)
        return MediaSession.MediaItemsWithStartPosition(
            queue.map(::mediaItem),
            found.index,
            if (found.index == first) positionMs else 0L,
        )
    }

    private data class Resumed(val index: Int, val track: CanonicalTrack, val source: TrackSource, val song: Song)

    /** 队列编辑要动播放器里的队列：先把 [dormant] 原样装进去（不解析、不开播），按播放时再走空地址的解析。 */
    private fun materializeDormant(player: MediaController) {
        val saved = dormant ?: return
        dormant = null
        if (player.mediaItemCount > 0) return
        player.setMediaItems(base.value.queue.map(::mediaItem), saved.index, saved.cursor.positionMs)
        // 和 resumeDormant 一样：休眠时翻的随机 / 循环不能因为装队列丢掉
        player.shuffleModeEnabled = base.value.shuffle
        player.repeatMode = base.value.repeat.toPlayerRepeatMode()
        // 有地址的休眠曲目不会走换源回调，先准备但不开播，之后的播放键才可以继续。
        if (saved.current.url.isNotBlank()) player.prepare()
    }

    /** 等播放真正开始（缓冲或在放）。组件的广播接收器等到这时候才结束，前台服务在点击给的豁免窗口里起来。 */
    private suspend fun awaitPlaybackStart(timeoutMs: Long = WIDGET_START_TIMEOUT_MS): Boolean {
        val player = controller ?: return false
        if (!player.playWhenReady) return true
        return withTimeoutOrNull(timeoutMs) {
            while (!(player.playWhenReady &&
                    (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING))
            ) {
                delay(100)
            }
            true
        } ?: false
    }

    private fun widgetSnapshot(ui: MusicUiState, at: PositionAnchor, player: MediaController?): PlaybackSnapshot? {
        val song = ui.current ?: return null
        if (ui.queue.isEmpty()) return null
        val live = player != null && dormant == null && player.mediaItemCount > 0
        val index = ui.queue.indexOfFirst { it.key == song.key }.coerceAtLeast(0)
        val looping = ui.repeat != RepeatMode.Off && ui.queue.size > 1
        return PlaybackSnapshot(
            song = song,
            index = index,
            queueSize = ui.queue.size,
            playing = ui.playing,
            live = live,
            positionMs = if (at.key == song.key) at.positionMs else 0L,
            anchorAt = at.at,
            speed = at.speed,
            durationMs = ui.duration,
            lyrics = if (ui.lyricsKey == song.key) ui.lyrics else "",
            lyricsReady = ui.lyricsKey == song.key,
            seed = ui.coverSeed,
            seedCover = ui.coverSeedUrl,
            sourceName = ui.currentSource?.actualProviderName ?: providerName(song.source),
            quality = ui.playbackQualityLabel,
            feedModeId = ui.listeningFeed?.takeUnless { it.aggregate }?.modeId.orEmpty(),
            hasPrevious = ui.queue.size > 1,
            hasNext = index < ui.queue.lastIndex || looping || ui.listeningFeed != null,
            lyricText = ui.lyricText,
            // 小组件的收藏图标要和 App 内一样按歌曲原平台判断。
            favoriteKey = favoriteSourceSong(song, ui.current, ui.currentTrack?.primarySource?.song).key,
        )
    }

    // ---------- 桌面小组件 ----------

    /**
     * MainActivity 每次创建时调；[fresh] 是全新启动（不是配置变化重建），收起上次留下的播放页和海报墙。
     * 进程被杀后系统带着 savedInstanceState 恢复任务也是全新启动：ViewModel 是新的，
     * [uiLaunched] 还是 false，不能只看 savedInstanceState。进程还活着时播放服务和恢复可能早就跑完了，
     * [launchRestoreSettled] 不再重置，否则这次启动页永远等不到下一个回调。
     */
    fun onUiLaunched(fresh: Boolean, fromLauncher: Boolean = false) {
        if (fresh || !uiLaunched.value) {
            base.update { it.copy(playerOpen = false, posterOpen = false) }
            autoPlayOnLaunch = true
            launchedFromLauncher = fromLauncher
            launchOverlay = null
            // 进程可能先被服务或媒体键拉起，restoreDormant 的早退路径不会读到这个设置。
            viewModelScope.launch {
                val settings = app.settings.state.first()
                autoPlayLastOnDisk = settings.autoPlayLast
                // 从桌面图标启动才按「启动页」直接盖上播放页 / 海报墙；通知、小组件和打开文件各走各的落点
                if (fromLauncher) launchOverlay = StartupPage.byId(settings.startupTab)?.takeIf { it.isOverlay }
                resolveLaunchOverlay()
                maybeAutoPlayOnLaunch()
            }
        }
        connectController()
        uiLaunched.value = true
        maybeAutoPlayOnLaunch()
    }

    fun openFromWidget(target: WidgetTarget) {
        _widgetTarget.value = target
    }

    fun consumeWidgetTarget() {
        _widgetTarget.value = null
    }

    fun requestLyricsView() {
        _lyricsView.value = true
    }

    fun consumeLyricsView() {
        _lyricsView.value = false
    }

    fun requestSearch(request: SearchRequest) {
        _searchRequest.value = request
    }

    fun consumeSearchRequest() {
        _searchRequest.value = null
    }

    /**
     * 组件上的播放、上一首、下一首（[action] 为 play / next / previous）。播放器里有歌就直接操作；
     * 空的（进程刚被组件拉起）就从上次的位置接着放。开始放了才返回，返回值是成没成。
     */
    suspend fun widgetTransport(action: String): Boolean {
        val player = awaitController() ?: return false
        restoreJob?.await()
        val sleeping = dormant
        if (sleeping != null && player.mediaItemCount == 0) {
            val target = when (action) {
                "next" -> dormantTargetIndex(sleeping.index, sleeping.songs.size, forward = true, base.value.repeat)
                "previous" -> dormantTargetIndex(sleeping.index, sleeping.songs.size, forward = false, base.value.repeat)
                else -> null
            }
            if (action == "next" || action == "previous") {
                if (target == null) return false
                return launchResume(target, 0L).await() && awaitPlaybackStart()
            }
            return launchResume().await() && awaitPlaybackStart()
        }
        if (player.mediaItemCount == 0) return false
        when (action) {
            "play" -> if (player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)) {
                player.pause()
                return true
            } else {
                player.play()
            }
            "next" -> if (!navigate(player, forward = true)) return false
            "previous" -> if (!navigate(player, forward = false)) return false
        }
        // 暂停时切歌只换曲目，不等开播
        return if (player.playWhenReady) awaitPlaybackStart() else true
    }

    /** 组件上的收藏：收藏或取消当前这首。ViewModel 刚被组件拉起时等磁盘上的队列接上再读当前这首。 */
    suspend fun toggleFavoriteFromWidget(): Boolean {
        awaitController()
        restoreJob?.await()
        val song = base.value.current ?: return false
        val change = changeFavorite(favoriteWriteSong(song)) { text ->
            android.widget.Toast.makeText(app, text, android.widget.Toast.LENGTH_SHORT).show()
        }
        withTimeoutOrNull(6_000) { change?.platformJob?.join() }
        return true
    }

    // 主来源解析完成时 canonicalQueue 会变而 queue 不变，收藏状态也要跟着刷新。
    internal val mediaCardFavoriteQueueChanges = base.map { it.queue to it.canonicalQueue }.distinctUntilChanged()

    internal fun isMediaCardFavorite(mediaId: String?): Boolean {
        val key = mediaCardFavoriteSong(base.value, mediaId)?.key ?: return false
        return favorites.value.any { it.key == key }
    }

    /** 等队列恢复后再核对会话曲目，不能把旧卡片的点击应用到新歌。 */
    internal suspend fun toggleFavoriteFromMediaSession(action: String, currentMediaId: () -> String?): Boolean {
        awaitController() ?: return false
        restoreJob?.await()
        return applyMediaCardFavorite(action, currentMediaId()) { id ->
            val song = mediaCardFavoriteSong(base.value, id) ?: return@applyMediaCardFavorite null
            // 与播放页共用本地收藏事务；平台同步失败仍走现有提示，不撤销本地结果。
            changeFavorite(song)
        }
    }

    /** 调用方在共享锁内发起，等窗口实际挂上或移除后才确认。 */
    internal suspend fun applyFloatingLyricsEnabled(value: Boolean): Boolean = applyMediaCardLyrics(
        value = value,
        overlayAttached = FloatingLyricsService.overlayAttached,
        canEnable = { !app.isTelevision() && FloatingLyricsService.hasPermission(app) },
        saveEnabled = { app.settings.floatingLyricsEnabled(it) },
        sync = { FloatingLyricsService.sync(app, it) },
    )

    fun setFloatingLyricsLocked(value: Boolean) = viewModelScope.launch {
        floatingLyricsCommandMutex.withLock {
            if (settingsState.value.floatingLyricsEnabled) app.settings.floatingLyricsLocked(value)
        }
    }

    internal suspend fun setFloatingLyricsFromOverlay(): Boolean = floatingLyricsCommandMutex.withLock {
        applyFloatingLyricsEnabled(false)
    }

    /** 组件里点榜单 / 歌单的一行（[startKey]）或“播放全部”“随机播放”：放整份列表，不弹出播放页。 */
    suspend fun playListFromWidget(songs: List<Song>, startKey: String?, shuffle: Boolean = false): Boolean {
        if (songs.isEmpty()) return false
        val player = awaitController() ?: return false
        if (shuffle) player.shuffleModeEnabled = true
        val start = when {
            shuffle -> songs.indices.random()
            startKey != null -> songs.indexOfFirst { it.key == startKey }.coerceAtLeast(0)
            else -> 0
        }
        if (!playNow(songs[start], songs, openPlayer = false)) return false
        return awaitPlaybackStart()
    }

    /** 组件上的听歌模式播放键：在后台开始漫游，不打开 App。失败时返回 false（错误写进 playbackNotice）。 */
    suspend fun playModeFromWidget(providerId: String, mode: ListeningMode): Boolean {
        awaitController() ?: return false
        val error = startListeningFeed(providerId, mode, cookieFor(providerId), openPlayer = false)
        if (error != null) {
            base.update { it.copy(playbackNotice = error) }
            return false
        }
        return awaitPlaybackStart()
    }

    // ---------- settings ----------

    fun selectProvider(id: String) = viewModelScope.launch {
        app.settings.provider(id)
    }

    fun selectTheme(value: String) = viewModelScope.launch { app.settings.theme(value) }
    fun setLayoutMode(value: LayoutMode) = viewModelScope.launch { app.settings.layoutMode(value.name) }
    fun setColorSource(value: ColorSource) = viewModelScope.launch { app.settings.colorSource(value.name) }
    fun setCustomSeed(value: Int) = viewModelScope.launch {
        app.settings.customSeed(value)
        app.settings.colorSource(ColorSource.Custom.name)
    }
    fun setBrowseStyle(value: SchemeStyle) = viewModelScope.launch { app.settings.browseStyle(value.name) }
    fun setPlayerStyle(value: SchemeStyle) = viewModelScope.launch { app.settings.playerStyle(value.name) }
    fun setContrast(value: Float) = viewModelScope.launch { app.settings.contrast(value) }
    fun setInterfaceScale(value: Int) = viewModelScope.launch { app.settings.interfaceScale(value) }
    fun setFontScale(value: FontScale) = viewModelScope.launch { app.settings.fontScale(value.scale) }
    fun setHapticStrength(value: com.github.mytv.music.data.HapticStrength) =
        viewModelScope.launch { app.settings.hapticStrength(value) }
    fun setAmoled(value: Boolean) = viewModelScope.launch { app.settings.amoled(value) }
    fun setBlurMode(value: BlurMode) = viewModelScope.launch { app.settings.blurMode(value.name) }

    // ---------- sleep timer ----------

    fun startSleepTimer(minutes: Int) = app.sleepTimer.start(minutes, settingsState.value.sleepFade)
    fun sleepAfterCurrent() = app.sleepTimer.stopAfterCurrent()
    fun cancelSleepTimer() = app.sleepTimer.cancel()
    fun setSleepFade(value: Boolean) = viewModelScope.launch { app.settings.sleepFade(value) }
    fun setCrossfadeEnabled(value: Boolean) = viewModelScope.launch { app.settings.crossfadeEnabled(value) }
    fun setCrossfadeSeconds(value: Int) = viewModelScope.launch { app.settings.crossfadeSeconds(value) }

    /**
     * 播放队列「切歌过渡」那一行的开关：就是总开关。方式是「不过渡」时打开等于什么都不变，改成智能过渡。
     */
    fun setCrossfadeFromQueue(on: Boolean) = viewModelScope.launch {
        if (on && settingsState.value.crossfadeMode == com.github.mytv.music.data.CrossfadeMode.None.name) {
            app.settings.crossfadeMode(com.github.mytv.music.data.CrossfadeMode.Automix)
        }
        app.settings.crossfadeEnabled(on)
    }

    fun setCrossfadeAnimation(value: com.github.mytv.music.data.CrossfadeAnimation) =
        viewModelScope.launch { app.settings.crossfadeAnimation(value) }

    fun setCrossfadeMode(value: com.github.mytv.music.data.CrossfadeMode) =
        viewModelScope.launch { app.settings.crossfadeMode(value) }
    fun setReduceMotion(value: Boolean) = viewModelScope.launch { app.settings.reduceMotion(value) }
    fun setVolumeNormalization(value: Boolean) =
        viewModelScope.launch { app.settings.volumeNormalization(value) }

    /**
     * 播放器音量：应用内的增益，和系统音量相乘，互不影响。写进 DataStore 后由
     * MyMusicApp 的收集任务同步到音频处理链，改完下一帧就生效，不用重开播放器。
     */
    fun setPlayerVolume(value: Int) =
        viewModelScope.launch { app.settings.playerVolume(value) }
    /**
     * 播放倍速：写进 DataStore 后由播放服务的收集任务写回播放器，改完马上生效，切歌后保持。
     */
    fun setPlaybackSpeed(value: Float) =
        viewModelScope.launch { app.settings.playbackSpeed(value) }
    fun setExclusivePlayback(value: Boolean) =
        viewModelScope.launch { app.settings.exclusivePlayback(value) }
    fun setAutoPlayLast(value: Boolean) =
        viewModelScope.launch { app.settings.autoPlayLast(value) }
    fun setAudioOutputMode(value: com.github.mytv.music.data.AudioOutputMode) =
        viewModelScope.launch { app.settings.audioOutputMode(value) }
    /**
     * 当前网络下生效的音质偏好。设置页、换源解析和播放取流都从这里取，
     * 避免「界面显示一档、实际按另一档取流」。
     */
    private fun effectiveAudioQuality(settings: AppSettings = audioQualitySettings): AudioQuality =
        resolveAudioQualityPreference(
            wifi = settings.audioQuality,
            mobile = settings.audioQualityMobile,
            network = app.audioQualityNetwork(),
        )

    /**
     * 音质偏好按网络分开设置；[value] 为空串表示移动网络跟随 Wi-Fi。
     * 只有「当前网络下生效的档位」真的变了才作废已解析地址，改另一张网络的设置不打断正在播的队列。
     */
    fun setAudioQuality(network: AudioQualityNetwork, value: String) = viewModelScope.launch {
        val settings = audioQualitySettings
        val current = when (network) {
            AudioQualityNetwork.Wifi -> settings.audioQuality
            AudioQualityNetwork.Mobile -> settings.audioQualityMobile
        }
        if (current == value) return@launch
        when (network) {
            AudioQualityNetwork.Wifi -> app.settings.audioQuality(value)
            AudioQualityNetwork.Mobile -> app.settings.audioQualityMobile(value)
        }
        // 用写入后的设置计算，别等 StateFlow 下一帧：数据还没回流时读到的仍是旧偏好，会漏掉作废
        val updated = when (network) {
            AudioQualityNetwork.Wifi -> settings.copy(audioQuality = value)
            AudioQualityNetwork.Mobile -> settings.copy(audioQualityMobile = value)
        }
        audioQualitySettings = updated
        if (!qualityTracker.changed(effectiveAudioQuality(updated))) return@launch
        invalidateResolvedStreams()
    }

    /**
     * 偏好或网络变了，旧地址缓存和队列里预解析的 URL 都不能再用；当前正在播的那首不动，
     * 从下一首起按新档位重新取流，避免已经在队列里的 QQ/网易/咪咕等平台继续放旧档。
     */
    private fun invalidateResolvedStreams() {
        // 在途预取也是按旧网络/旧档取流：取消并换一代，晚到的结果不能写回；重置后下一轮按新档重新预取
        prefetchRevision.invalidate()
        prefetchJob?.cancel()
        prefetchJob = null
        prefetchIndex = -1
        prefetchKey = ""
        prefetchAt = 0L
        resolver.clearCache()
        val currentIndex = controller?.currentMediaItemIndex
            ?: base.value.queue.indexOfFirst { it.key == base.value.current?.key }
        val queued = base.value.queue
        val updated = queued.mapIndexed { index, song ->
            if (index != currentIndex && song.source != LOCAL_SOURCE && song.url.isNotBlank()) {
                song.copy(url = "")
            } else {
                song
            }
        }
        if (updated != queued) {
            val player = controller
            updated.forEachIndexed { index, song ->
                if (song != queued[index] && player != null && index < player.mediaItemCount) {
                    player.replaceMediaItem(index, mediaItem(song))
                }
            }
            base.value = base.value.copy(queue = updated)
        }
    }

    /**
     * 网络切换（Wi-Fi ⇄ 移动网络）只影响下一次取流：当前正在放的这首不重开，
     * 队列里预解析的地址作废，下一首按新网络对应的偏好重新解析。
     */
    private fun scheduleQualityNetworkCheck() {
        viewModelScope.launch {
            // 设置还没加载完时读到的是启动默认值，这时的网络事件不能当基线
            if (!_settingsReady.value) return@launch
            if (!qualityTracker.changed()) return@launch
            invalidateResolvedStreams()
        }
    }

    private fun registerQualityNetworkCallback() {
        val manager = app.getSystemService(ConnectivityManager::class.java) ?: return
        connectivityManager = manager
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                manager.registerDefaultNetworkCallback(qualityNetworkCallback)
            } else {
                manager.registerNetworkCallback(
                    NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build(),
                    qualityNetworkCallback,
                )
            }
        }
    }

    fun setLyricsBackground(value: LyricsBackgroundMode) = viewModelScope.launch { app.settings.lyricsBackground(value) }
    fun setNotificationLyricsMode(value: NotificationLyricsMode) =
        viewModelScope.launch { app.settings.notificationLyricsMode(value) }
    fun setFloatingLyricsEnabled(value: Boolean) = viewModelScope.launch {
        floatingLyricsCommandMutex.withLock {
            if (value && app.isTelevision()) {
                message("TV 不提供桌面歌词")
                return@launch
            }
            if (value && !FloatingLyricsService.hasPermission(app)) {
                message("还没有悬浮窗权限，请在系统设置中允许 myMusic 显示在其他应用上层")
                return@launch
            }
            if (value) app.settings.floatingLyricsLocked(false)
            val synced = applyFloatingLyricsEnabled(value)
            if (!value) app.settings.floatingLyricsLocked(false)
            message(
                when {
                    synced && value -> "悬浮歌词已开启，可拖动位置；点歌词返回应用"
                    synced -> "悬浮歌词已关闭"
                    value -> "系统暂时无法启动悬浮歌词，请稍后再试"
                    else -> "悬浮歌词暂时无法关闭，请稍后再试"
                },
            )
        }
    }
    fun syncPlaybackIsland() {
        if (_settingsReady.value) PlaybackIslandService.sync(app, settingsState.value.playbackIslandMode)
    }

    fun setPlaybackIslandMode(value: PlaybackIslandMode) = viewModelScope.launch {
        if (value != PlaybackIslandMode.Off && app.isTelevision()) {
            message("电视不提供悬浮播放岛")
            return@launch
        }
        val native = PlaybackIslandSupport.detect(app)
        val requested = floatingIslandRequested(value, native.supported, television = false)
        if (requested && !PlaybackIslandService.hasPermission(app)) {
            message("还没有悬浮窗权限，请允许 myMusic 显示在其他应用上层")
            return@launch
        }
        app.settings.playbackIslandMode(value)
        val synced = PlaybackIslandService.sync(app, value)
        message(
            when {
                value == PlaybackIslandMode.Off -> "悬浮播放岛已关闭，系统媒体通知不受影响"
                value == PlaybackIslandMode.Auto && native.supported -> "已优先使用${native.kind.label}，悬浮岛自动让路"
                synced -> "悬浮播放岛已开启，播放歌曲后显示在屏幕顶部"
                else -> "系统暂时不允许启动悬浮岛，请回到应用后再试"
            },
        )
    }
    /**
     * 桌面歌词的颜色和字号。只写设置：悬浮窗自己盯着设置变（FloatingLyricsService.startObservers），
     * 开着的时候立刻生效，不用重启服务；关着的时候下次打开就是新样子。
     */
    fun setFloatingLyricsColor(textColor: Int? = null, secondaryColor: Int? = null) = viewModelScope.launch {
        app.settings.floatingLyricsStyle { style ->
            style.copy(
                textColor = textColor ?: style.textColor,
                secondaryColor = secondaryColor ?: style.secondaryColor,
            )
        }
    }

    fun setFloatingLyricsStyle(transform: (FloatingLyricsStyle) -> FloatingLyricsStyle) =
        viewModelScope.launch { app.settings.floatingLyricsStyle(transform) }

    fun setFloatingLyricsFollowCoverColor(value: Boolean) = viewModelScope.launch {
        app.settings.floatingLyricsStyle { it.copy(followCoverColor = value) }
    }

    /** 字号倍率，夹在 [FLOATING_LYRICS_FONT_SCALE_RANGE]：设置页的滑块和服务读数用它，两边永远一致。 */
    fun setFloatingLyricsFontScale(value: Float) = viewModelScope.launch {
        app.settings.floatingLyricsStyle { style -> style.copy(fontScale = clampFloatingLyricsFontScale(value)) }
    }

    fun setLyriconProviderEnabled(value: Boolean) = viewModelScope.launch { app.settings.lyriconProviderEnabled(value) }
    fun setLyriconSubscriberEnabled(value: Boolean) = viewModelScope.launch { app.settings.lyriconSubscriberEnabled(value) }
    fun setSuperLyricEnabled(value: Boolean) = viewModelScope.launch { app.settings.superLyricEnabled(value) }
    fun setRhythmIntensity(value: RhythmIntensity) = viewModelScope.launch { app.settings.rhythmIntensity(value) }
    fun setCoverShape(value: CoverShapeChoice) = viewModelScope.launch { app.settings.coverShape(value) }
    fun setTvAmbientClock(value: Boolean) = viewModelScope.launch { app.settings.tvAmbientClock(value) }
    fun setTvPlayerDigitShortcuts(value: Boolean) = viewModelScope.launch { app.settings.tvPlayerDigitShortcuts(value) }
    fun setTvDockPrefs(transform: (com.github.mytv.music.data.TvDockPrefs) -> com.github.mytv.music.data.TvDockPrefs) =
        viewModelScope.launch { app.settings.tvDock(transform) }
    fun setTabletopTop(value: TabletopTop) = viewModelScope.launch { app.settings.tabletopTop(value) }
    fun setTvProgressStyle(value: TvProgressStyle) = viewModelScope.launch { app.settings.tvProgressStyle(value) }
    fun setTvNowPlaying(value: TvNowPlaying) = viewModelScope.launch { app.settings.tvNowPlaying(value) }
    fun setKeepScreenOn(value: Boolean) = viewModelScope.launch { app.settings.keepScreenOn(value) }
    fun setTvBackgroundPlay(value: Boolean) = viewModelScope.launch { app.settings.tvBackgroundPlay(value) }
    fun setTvQrCorner(value: TvQrCorner) = viewModelScope.launch { app.settings.tvQrCorner(value) }
    fun setRhythmOffset(value: Int) = viewModelScope.launch { app.settings.rhythmOffsetMs(value) }
    fun setRhythmDebug(value: Boolean) = viewModelScope.launch { app.settings.rhythmDebug(value) }
    fun setPosterPrefs(transform: (PosterPrefs) -> PosterPrefs) = viewModelScope.launch { app.settings.poster(transform) }
    fun setSwipePrefs(transform: (com.github.mytv.music.data.SwipePrefs) -> com.github.mytv.music.data.SwipePrefs) =
        viewModelScope.launch { app.settings.swipe(transform) }
    fun setSharePrefs(transform: (com.github.mytv.music.data.SharePrefs) -> com.github.mytv.music.data.SharePrefs) =
        viewModelScope.launch { app.settings.share(transform) }
    fun setLyricStage(transform: (LyricStagePrefs) -> LyricStagePrefs) = viewModelScope.launch { app.settings.lyricStage(transform) }
    fun setLyricText(transform: (LyricTextPrefs) -> LyricTextPrefs) = viewModelScope.launch { app.settings.lyricText(transform) }
    suspend fun lyricMemory(songKey: String): LyricMemoryEntry? = app.settings.lyricMemory(songKey)

    /** 记下这首歌随机到的模式或测到的速度；离开播放页也要写完，所以挂在应用作用域上。 */
    fun rememberLyric(songKey: String, update: (LyricMemoryEntry) -> LyricMemoryEntry) {
        app.appScope.launch { app.settings.rememberLyric(songKey, update) }
    }

    suspend fun lyricMemoryModeCount(): Int = app.settings.lyricMemoryModeCount()

    /** 忘掉每首歌随机到的模式；挂在应用作用域上，面板关了也会写完。返回撤销要用的原值。 */
    suspend fun forgetLyricModes(): Map<String, String> = app.appScope.async { app.settings.forgetLyricModes() }.await()

    suspend fun restoreLyricModes(modes: Map<String, String>) {
        app.appScope.async { app.settings.restoreLyricModes(modes) }.await()
    }
    fun setCollectionView(value: CollectionView) = viewModelScope.launch { app.settings.collectionView(value) }
    fun setLibraryPlaylistSort(value: LibraryPlaylistSort) = viewModelScope.launch { app.settings.libraryPlaylistSort(value) }
    fun toggleLibraryPlaylistReverse() = viewModelScope.launch { app.settings.toggleLibraryPlaylistReversed() }
    fun setMiniPlayerTarget(value: MiniPlayerTarget) = viewModelScope.launch { app.settings.miniPlayerTarget(value) }
    fun setShowBottomNav(value: Boolean) = viewModelScope.launch { app.settings.showBottomNav(value) }

    fun setPlaybackMode(mode: PlaybackMode) = viewModelScope.launch {
        app.settings.saveAggregation(settingsState.value.aggregation.copy(playbackMode = mode))
    }

    fun setPinnedProvider(id: String?) = viewModelScope.launch {
        app.settings.saveAggregation(
            settingsState.value.aggregation.copy(
                pinnedProvider = id,
                playbackMode = if (id == null) PlaybackMode.Auto else PlaybackMode.Pinned,
            )
        )
    }

    fun setAllowPreview(value: Boolean) = viewModelScope.launch {
        searchEngine.clearCache()
        app.settings.saveAggregation(settingsState.value.aggregation.copy(allowPreview = value))
    }

    fun setMatchStrictness(value: MatchStrictness) = viewModelScope.launch {
        searchEngine.clearCache()
        app.settings.saveAggregation(settingsState.value.aggregation.copy(matchStrictness = value))
    }

    fun setStartupTab(route: String) = viewModelScope.launch { app.settings.startupTab(route) }

    /** 导航栏里显示 / 隐藏一个顶层入口；「我的」里有设置入口，不允许隐藏。 */
    fun setTabHidden(route: String, hidden: Boolean) {
        val known = TopTab.entries.map { it.route }
        if (route !in known) return
        if (hidden && route == TopTab.Library.route) {
            message("「我的」里有设置入口，不能隐藏")
            return
        }
        viewModelScope.launch {
            val current = settingsState.value.hiddenTabs
                .filterTo(linkedSetOf()) { it in known && it != TopTab.Library.route }
            val next = if (hidden) current + route else current - route
            app.settings.hiddenTabs(next)
        }
    }

    fun setRemoteShortcut(keyCode: Int, longPress: Boolean, action: RemoteShortcutAction) =
        viewModelScope.launch { app.settings.remoteShortcut(keyCode, longPress, action) }

    fun removeRemoteShortcut(keyCode: Int, longPress: Boolean) =
        viewModelScope.launch { app.settings.removeRemoteShortcut(keyCode, longPress) }

    /** 电视布局下才让遥控器快捷指令接管按键。 */
    fun remoteShortcutKeysEnabled(): Boolean = isTvLayout()

    /** 遥控器快捷指令触发的动作；「退出应用」由 Activity 自己 finish，不经过这里。 */
    fun runRemoteShortcut(action: RemoteShortcutAction) {
        when (action) {
            RemoteShortcutAction.PlayPause -> transport("play")
            RemoteShortcutAction.OpenPlayer ->
                if (base.value.current == null) message("队列还是空的，先挑一首歌播放") else openPlayer(true)
            RemoteShortcutAction.PosterWall ->
                if (base.value.queue.isEmpty()) message("队列还是空的，先挑一首歌播放") else openPosterWall()
            RemoteShortcutAction.Exit -> Unit
        }
    }

    /**
     * 音乐源开关。关掉的平台从启用列表和优先列表里一起消失：聚合搜索、来源条、换源都不再用它，
     * 之后想用得在「音乐源」里重新打开。
     */
    fun toggleAggregateProvider(id: String) = viewModelScope.launch {
        val current = settingsState.value.aggregation
        val enabled = current.enabledProviders.toMutableList()
        val priority = current.providerPriority.toMutableList()
        if (id in enabled) {
            enabled.remove(id)
            priority.remove(id)
        } else {
            // 重新打开的排到最后：顺序是用户自己排的，不猜它想插在哪儿
            enabled += id
            priority.remove(id)
            priority += id
        }
        searchEngine.clearCache()
        app.settings.saveAggregation(
            current.copy(
                enabledProviders = enabled,
                providerPriority = priority,
                // 关掉洛雪记下来，导入脚本时不再自动启用；重新打开时清掉
                lxDismissed = if (id == LxPlatform.PROVIDER_ID) id !in enabled else current.lxDismissed,
            ),
        )
    }

    /** 音乐源排序：只在已启用的平台之间挪。这个顺序同时决定聚合搜索、来源条和换源的先后。 */
    fun moveSource(id: String, delta: Int) = viewModelScope.launch {
        val current = settingsState.value.aggregation
        val available = base.value.providers.map { it.id }.toSet() + LxPlatform.PROVIDER_ID
        // 只排还在平台上的：已经下线的 id 不占位置，否则挪完看着没动
        val list = current.enabledProviders.filter { it in available }.toMutableList()
        val index = list.indexOf(id)
        if (index < 0) return@launch
        val target = (index + delta).coerceIn(0, list.lastIndex)
        if (target == index) return@launch
        list.add(target, list.removeAt(index))
        searchEngine.clearCache()
        app.settings.saveAggregation(current.copy(enabledProviders = list))
    }

    /** 音乐源恢复默认的平台与顺序；换源模式、匹配严格度这些不动。 */
    fun resetSources() = viewModelScope.launch {
        val defaults = AggregationSettings()
        searchEngine.clearCache()
        app.settings.saveAggregation(
            settingsState.value.aggregation.copy(
                enabledProviders = defaults.enabledProviders,
                providerPriority = defaults.providerPriority,
            )
        )
    }

    fun clearMatchCache() {
        searchEngine.clearCache()
        resolver.clearCache()
        viewModelScope.launch(Dispatchers.IO) { runCatching { aggregateDao.clearMatches() } }
        message("已清除匹配缓存")
    }

    fun clearMediaCache() = viewModelScope.launch(Dispatchers.IO) {
        runCatching { app.mediaCache.keys.toList().forEach { app.mediaCache.removeResource(it) } }
        runCatching { File(app.cacheDir, SodaProvider.SODA_CACHE_DIR).deleteRecursively() }
        message("已清除播放缓存")
    }

    suspend fun mediaCacheSize(): Long = withContext(Dispatchers.IO) {
        runCatching {
            val sodaCache = File(app.cacheDir, SodaProvider.SODA_CACHE_DIR)
                .listFiles()?.sumOf { it.length() } ?: 0L
            app.mediaCache.cacheSpace + sodaCache
        }.getOrDefault(0L)
    }

    fun setCacheLimit(mb: Int) = viewModelScope.launch { app.settings.cacheLimitMb(mb) }
    fun setSaveWhileListening(value: Boolean) = viewModelScope.launch { app.settings.saveWhileListening(value) }

    /** 设置备份导出到系统文件选择器选好的文件。 */
    fun exportSettingsBackup(uri: Uri) = viewModelScope.launch {
        val context = getApplication<Application>()
        val result = runCatching {
            SettingsBackup.writeTo(context, uri, app.settings.exportBackup())
        }
        result.onSuccess { message("已导出设置备份") }
            .onFailure { error ->
                if (error is CancellationException) throw error
                message("导出设置失败：${error.message.orEmpty()}", error = true)
            }
    }

    /** 没有系统文件选择器（电视盒子）时的导出：直接写到 Download/myMusic，照听歌统计导出的做法。 */
    fun exportSettingsBackupToDownload() = viewModelScope.launch {
        val context = getApplication<Application>()
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val name = SettingsBackup.fileName()
                DownloadExport.exportText(context, name, SettingsBackup.MIME, app.settings.exportBackup())
                name
            }
        }
        result.onSuccess { name -> message("已导出设置到 Download/${DownloadExport.FOLDER}/$name") }
            .onFailure { error ->
                if (error is CancellationException) throw error
                message("导出设置失败：${error.message.orEmpty()}", error = true)
            }
    }

    /** 从备份文件恢复设置：整份覆盖当前设置，歌单、收藏、下载不动。 */
    fun importSettingsBackup(uri: Uri) = viewModelScope.launch {
        val context = getApplication<Application>()
        val result = runCatching {
            app.settings.importBackup(SettingsBackup.readFrom(context, uri))
        }
        result.onSuccess { count ->
            onSettingsImported()
            message("已导入设置备份（$count 项）")
        }.onFailure { error ->
            if (error is CancellationException) throw error
            message(error.message?.takeIf { it.isNotBlank() } ?: "导入设置失败", error = true)
        }
    }

    /** 导入备份后，把内存里缓存的设置快照重新对齐（音质偏好、听歌来源权重）；其余部分跟着设置流自动更新。 */
    private suspend fun onSettingsImported() {
        val settings = runCatching { app.settings.state.first() }.getOrNull() ?: return
        audioQualitySettings = settings
        aggregatePreference = settings.aggregateListenSources?.let(::parseAggregateSources)
        aggregateWeights = settings.aggregateListenWeights?.let { raw ->
            runCatching { json.decodeFromString<Map<String, Int>>(raw) }.getOrNull()
        }.orEmpty()
        publishAggregateSelection()
        if (qualityTracker.changed(effectiveAudioQuality(settings))) invalidateResolvedStreams()
    }

    fun startLogin(providerId: String = settingsState.value.provider, type: String = "qq") {
        loginJob?.cancel()
        loginJob = viewModelScope.launch {
            val created = app.repository.createLogin(providerId, type)
            base.value = base.value.copy(login = created, loginStatus = "等待扫码", loginProviderId = providerId)
            repeat(40) {
                delay(3000)
                val result = app.repository.checkLogin(created.sessionId, created.session.key)
                base.value = base.value.copy(loginStatus = result.message.ifBlank { result.status })
                if (result.status == "success" && result.cookie.isNotBlank()) {
                    app.settings.cookie(providerId, result.cookie)
                    app.sync.onLocalChange()
                    base.value = base.value.copy(login = null, loginProviderId = "")
                    // 新账号的资料必须重拉：缓存里可能是同一个平台上一个人的旧资料
                    refreshAccountProfile(providerId, result.cookie, force = true)
                    return@launch
                }
                if (result.status == "expired" || result.status == "failed") return@launch
            }
        }
    }

    /** 用户名密码登录（music.op.wiki）：成功后走和 Cookie 登录完全相同的保存与资料刷新流程。 */
    fun loginWithPassword(providerId: String, username: String, password: String) {
        if (username.isBlank() || password.isBlank()) return
        loginJob?.cancel()
        base.value = base.value.copy(login = null, loginStatus = "登录中…", loginProviderId = providerId)
        loginJob = viewModelScope.launch {
            val provider = NativeProviders.get(providerId)
            if (provider == null) {
                base.value = base.value.copy(loginStatus = "登录失败：找不到这个平台")
                return@launch
            }
            val cookie = try {
                provider.passwordLogin(username.trim(), password)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                base.value = base.value.copy(loginStatus = "登录失败：${error.message ?: "网络错误"}")
                return@launch
            }
            saveCookie(providerId, cookie)
            message("已登录${provider.info.name}")
        }
    }

    fun saveCookie(providerId: String = settingsState.value.provider, cookie: String) = viewModelScope.launch {
        if (providerId == SodaProvider.SODA_PROVIDER_ID) {
            AppLog.i(
                "Soda",
                "保存汽水 Cookie：${if (cookie.isBlank()) "已清空" else SodaProvider.cookieFieldNames(cookie)}",
            )
        }
        resolver.clearCache()
        searchEngine.clearCache()
        val previousCookie = settingsState.value.cookies[providerId].orEmpty()
        app.settings.cookie(providerId, cookie)
        app.sync.onLocalChange()
        base.value = base.value.copy(login = null, loginProviderId = "")
        maybePromptPlatformImport(providerId, previousCookie, cookie)
        // 换了一份 Cookie 就重拉资料；清空 Cookie 时把缓存里那份也丢掉，别留着上一个号的头像
        if (cookie.isBlank()) {
            accountInfoJobs.remove(providerId)?.cancel()
            _accountProfiles.update { it - providerId }
            _loginExpired.update { it - providerId }
            accountProfileCache = accountProfileCache - providerId
            app.accountProfiles.remove(providerId)
        } else {
            _loginExpired.update { it - providerId }
            refreshAccountProfile(providerId, cookie, force = true)
        }
        message("Cookie 已保存")
    }

    /**
     * 拉取登录账号的资料给账号卡片；失败就保持上次那份（缓存或空），界面退化成「已登录」。
     *
     * 两个坑都在这里堵：
     * - 资料接口是每个平台各自的用户信息，Cookie 不变就只会在冷启动触发一次，失败一次等于
     *   永远不再显示，所以带重试；
     * - 拉到的结果落盘，冷启动先显示上次的，后台再静默刷新。
     *
     * [force] 为真时无视缓存新旧直接重拉：刚登录/刚粘贴 Cookie、用户打开了平台账号页。
     */
    private fun refreshAccountProfile(providerId: String, cookie: String, force: Boolean = false) {
        if (cookie.isBlank()) return
        if (force) accountInfoJobs.remove(providerId)?.cancel()
        if (accountInfoJobs[providerId]?.isActive == true) return
        accountInfoJobs[providerId] = viewModelScope.launch {
            val cached = accountProfileCache[providerId]
            if (!force && cached != null && !cached.isStale()) return@launch
            repeat(ACCOUNT_INFO_ATTEMPTS) { attempt ->
                // 直接找平台要：repository 那层把异常吞成 null，分不出「网络不通」和「登录已过期」
                val result = runCatching {
                    com.github.mytv.music.data.native.NativeProviders.get(providerId)?.accountInfo(cookie)
                }
                val info = result.getOrNull()
                val expired = result.exceptionOrNull() is SodaLoginExpiredException
                // 只在「确定失效」时置位、「确定还好」时清除：网络不通不该把失效标记擦掉
                if (expired) {
                    _loginExpired.update { it + providerId }
                } else if (info != null) {
                    _loginExpired.update { it - providerId }
                }
                // 只要接口通了就算成功：Apple 只给订阅状态，昵称和头像是空的，
                // 那种平台的昵称退回平台名，会员等级照样要显示出来
                if (info != null) {
                    val profile = accountProfileOf(providerId, providerName(providerId), info)
                    _accountProfiles.update { current -> current + (providerId to profile) }
                    accountProfileCache = accountProfileCache + (
                        providerId to CachedAccountProfile(
                            providerId,
                            profile.nickname,
                            profile.avatar,
                            profile.detail,
                            System.currentTimeMillis(),
                        )
                        )
                    app.accountProfiles.save(providerId, profile.nickname, profile.avatar, profile.detail)
                    return@launch
                }
                if (attempt < ACCOUNT_INFO_ATTEMPTS - 1) delay(ACCOUNT_INFO_RETRY_MS * (attempt + 1))
            }
        }
    }

    /**
     * 打开平台账号页时刷一遍：那是唯一看头像、昵称、会员等级的地方，进去就该是最新的。
     * [force] 传真会重新请求，传假则一天内拉过的平台直接用缓存。
     */
    fun refreshAccountProfiles(force: Boolean = true) {
        settingsState.value.cookies.forEach { (id, cookie) -> refreshAccountProfile(id, cookie, force) }
    }

    fun saveSodaSigner(url: String, token: String, enabled: Boolean = true) = viewModelScope.launch {
        resolver.clearCache()
        app.settings.sodaSigner(url, token, enabled)
        SodaProvider.configureSigner(url, token, enabled)
        message(
            when {
                !enabled -> "已关闭汽水签名器，会员整曲只会返回试听片段"
                url.isBlank() -> "已启用 SodaM 公共签名服务"
                else -> "汽水签名器已保存"
            },
        )
    }

    /**
     * 重置汽水扫码登录的设备身份（passport 的 `device_id` / `install_id`）。
     * 身份被服务端风控盯上时（扫码后一路 `error_code=7`、会话几天就失效）换一份新的；
     * 换了之后当前登录态多半会失效，要重新扫码。
     */
    fun resetSodaLoginDevice() = viewModelScope.launch {
        val (deviceId, installId) = app.settings.resetSodaLoginDevice()
        SodaProvider.configureLoginDevice(deviceId, installId)
        // 新身份拿不到旧会话：清掉 Cookie、过期标记和账号资料，避免继续用半套凭据取流。
        resolver.clearCache()
        searchEngine.clearCache()
        app.settings.cookie(SodaProvider.SODA_PROVIDER_ID, "")
        app.sync.onLocalChange()
        accountInfoJobs.remove(SodaProvider.SODA_PROVIDER_ID)?.cancel()
        _accountProfiles.update { it - SodaProvider.SODA_PROVIDER_ID }
        _loginExpired.update { it - SodaProvider.SODA_PROVIDER_ID }
        accountProfileCache = accountProfileCache - SodaProvider.SODA_PROVIDER_ID
        app.accountProfiles.remove(SodaProvider.SODA_PROVIDER_ID)
        message("已重置汽水登录设备，请重新扫码登录")
    }

    /**
     * Apple Music 匿名歌词中转总开关。关掉后 Apple 歌词只试 Apple 自己的接口，
     * 未登录用户等于没有歌词；好处是请求不再发给第三方服务。
     */
    fun setThirdPartyLyrics(enabled: Boolean) = viewModelScope.launch {
        app.settings.thirdPartyLyrics(enabled)
        AppleLyricsConfig.configure(enabled)
        message(if (enabled) "已开启 Apple Music 歌词中转" else "已关闭 Apple Music 歌词中转")
    }

    fun setMetadataFallback(enabled: Boolean) = viewModelScope.launch {
        app.settings.metadataFallback(enabled)
        message(if (enabled) "已开启公共歌词与封面补全" else "已关闭公共歌词与封面补全")
    }

    fun importLyricFont(slot: Int, uri: Uri) = viewModelScope.launch {
        try {
            val name = withContext(Dispatchers.IO) { LyricFonts.import(app, slot, uri) }
            if (slot == LYRIC_FONT_PRIMARY) app.settings.lyricFonts(primaryName = name)
            else app.settings.lyricFonts(fallbackName = name)
            message(if (slot == LYRIC_FONT_PRIMARY) "已导入首选歌词字体：$name" else "已导入回退歌词字体：$name")
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            message(error.message ?: "字体导入失败")
        }
    }

    fun clearLyricFont(slot: Int) = viewModelScope.launch {
        withContext(Dispatchers.IO) { LyricFonts.clear(app, slot) }
        if (slot == LYRIC_FONT_PRIMARY) app.settings.lyricFonts(primaryName = "")
        else app.settings.lyricFonts(fallbackName = "")
        message(if (slot == LYRIC_FONT_PRIMARY) "已恢复系统首选字体" else "已移除回退字体")
    }

    /** 播放上报总开关。关掉时丢掉还没发完的半条记录，不补报。 */
    fun setPlayReportEnabled(value: Boolean) = viewModelScope.launch {
        app.settings.playReportEnabled(value)
        PlayReportHub.setEnabled(value)
        message(if (value) "已开启播放上报，推荐会跟着听歌记录走" else "已关闭播放上报，不再回传播放记录")
    }

    /** 更新线路：写入设置后立即丢弃测速缓存，下一次检查按新线路排序。 */
    fun setGithubMirror(value: com.github.mytv.music.data.GithubMirror) = viewModelScope.launch {
        app.settings.githubMirror(value)
        message(if (value == com.github.mytv.music.data.GithubMirror.Auto) "已恢复自动测速" else "更新将优先走 ${value.label}")
    }

    fun logout(providerId: String = settingsState.value.provider) = viewModelScope.launch {
        app.repository.onLogout(providerId)
        resolver.clearCache()
        searchEngine.clearCache()
        app.settings.cookie(providerId, "")
        app.sync.onLocalChange()
        accountInfoJobs.remove(providerId)?.cancel()
        _accountProfiles.update { it - providerId }
        _loginExpired.update { it - providerId }
        accountProfileCache = accountProfileCache - providerId
        app.accountProfiles.remove(providerId)
        message("已退出平台账号")
    }

    /**
     * 设置页的扫码登录：状态写成中文短句（界面按“失败 / 已过期”判断能否刷新），
     * 获取二维码或轮询出错时不让异常冒出协程。
     */
    fun startQrLogin(providerId: String, type: String) {
        loginJob?.cancel()
        base.value = base.value.copy(login = null, loginStatus = "", loginProviderId = providerId)
        loginJob = viewModelScope.launch {
            val created = try {
                app.repository.createLogin(providerId, type)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                base.value = base.value.copy(login = null, loginStatus = "二维码获取失败：${error.message ?: "网络错误"}")
                return@launch
            }
            base.value = base.value.copy(login = created, loginStatus = "等待扫码", loginProviderId = providerId)
            // 轮询到二维码自己的有效期为止：短于 TTL 会先停轮询、把用户后来的扫码关在门外。
            // 汽水的二次验证要等用户在可见窗口里完成，窗口额外放宽。
            val windowMs = if (providerId == "soda") QR_POLL_WINDOW_MS * 3 else QR_POLL_WINDOW_MS
            val deadline = System.currentTimeMillis() + windowMs
            while (System.currentTimeMillis() < deadline) {
                delay(3000)
                val result = try {
                    app.repository.checkLogin(created.sessionId, created.session.key)
                } catch (error: CancellationException) {
                    throw error
                } catch (transient: Exception) {
                    // 单次轮询失败多半是网络抖动，继续等下一轮
                    continue
                }
                when (result.status) {
                    "success" -> if (result.cookie.isNotBlank()) {
                        resolver.clearCache()
                        searchEngine.clearCache()
                        val previousCookie = settingsState.value.cookies[providerId].orEmpty()
                        app.settings.cookie(providerId, result.cookie)
                        app.sync.onLocalChange()
                        _loginExpired.update { it - providerId }
                        accountInfoJobs.remove(providerId)?.cancel()
                        refreshAccountProfile(providerId, result.cookie, force = true)
                        base.value = base.value.copy(login = null, loginStatus = "", loginProviderId = "")
                        message("登录成功")
                        maybePromptPlatformImport(providerId, previousCookie, result.cookie)
                        return@launch
                    }
                    // 平台自己换了二维码（QQ 官方登录页会刷新），跟着换图，别让用户扫旧的
                    "waiting" -> {
                        val current = base.value.login?.session?.imageUrl.orEmpty()
                        if (result.imageUrl.isNotBlank() && result.imageUrl != current) {
                            base.value = base.value.copy(
                                login = base.value.login?.let {
                                    it.copy(session = it.session.copy(imageUrl = result.imageUrl))
                                },
                            )
                        }
                        base.value = base.value.copy(loginStatus = result.message.ifBlank { "等待扫码" })
                    }
                    "scanned" -> base.value = base.value.copy(loginStatus = "已扫码，请在手机上确认")
                    "expired" -> {
                        base.value = base.value.copy(loginStatus = "二维码已过期")
                        return@launch
                    }
                    "failed" -> {
                        base.value = base.value.copy(loginStatus = "登录失败：${result.message.ifBlank { "平台拒绝了这次登录" }}")
                        return@launch
                    }
                    // 汽水在扫码后也会回 waiting（error_code=7 限流冷却），此时沿用平台给的文案
                    else -> base.value = base.value.copy(loginStatus = result.message.ifBlank { "等待扫码" })
                }
            }
            base.value = base.value.copy(loginStatus = "二维码已过期")
        }
    }

    fun cancelLogin() {
        loginJob?.cancel()
        val sessionId = base.value.login?.sessionId.orEmpty()
        if (sessionId.isNotBlank()) runCatching { app.repository.cancelLogin(sessionId) }
        base.value = base.value.copy(login = null, loginStatus = "", loginProviderId = "")
    }

    // ---------- sync ----------

    fun syncNow() {
        app.sync.requestSync(manual = true)
    }

    fun connectSync(providerId: String, token: String, remote: String) {
        viewModelScope.launch { app.sync.connect(providerId, token.trim(), remote.trim()) }
    }

    fun connectWebDav(account: com.github.mytv.music.data.webdav.WebDavAccount) {
        viewModelScope.launch { app.sync.connectWebDav(account) }
    }

    /** account 为 null 时测本机已保存的 WebDAV 账号。 */
    fun testWebDav(account: com.github.mytv.music.data.webdav.WebDavAccount?) = app.sync.testWebDav(account)

    fun resolveInitialSync(strategy: SyncStrategy) {
        viewModelScope.launch { app.sync.resolveInitial(strategy) }
    }

    fun cancelInitialSync() = app.sync.cancelInitial()

    fun resolveSyncConflict(playlistId: String, strategy: SyncStrategy) {
        viewModelScope.launch { app.sync.resolveConflict(playlistId, strategy) }
    }

    fun setSyncAutoSync(enabled: Boolean) {
        viewModelScope.launch { app.sync.setAutoSync(enabled) }
    }

    fun setSyncWifiOnly(enabled: Boolean) {
        viewModelScope.launch { app.sync.setWifiOnly(enabled) }
    }

    fun disconnectSync() {
        viewModelScope.launch { app.sync.disconnect() }
    }

    fun exportLibrary(uri: Uri) {
        viewModelScope.launch { app.sync.export(uri) }
    }

    fun importLibrary(uri: Uri, strategy: SyncStrategy = SyncStrategy.Merge) {
        // 先嗅探：整库备份照旧合并，歌单文件、洛雪文件出预览
        if (strategy == SyncStrategy.Merge) openImport(uri) else viewModelScope.launch { app.sync.import(uri, strategy) }
    }

    // ---------- 歌单文件导出 / 导入（设计稿 06 节） ----------

    private val playlistTransfer by lazy {
        com.github.mytv.music.data.transfer.PlaylistTransfer(
            library = libraryDao,
            music = app.database.dao(),
            localRefs = { app.sync.localRefs },
            localSongs = {
                // 本地音乐库是懒加载的：只在文件里有本地歌时才碰它，最多等 5 秒读完
                val index = withTimeoutOrNull(5_000) { app.localLibrary.index.first { it.loaded } }
                index?.byId?.values.orEmpty().filter { it.onDevice }
                    .map { com.github.mytv.music.data.transfer.LocalCandidate(it.song, it.row.displayName) }
            },
            migu = { ids, onBatch ->
                (com.github.mytv.music.data.native.NativeProviders.get("migu") as? com.github.mytv.music.data.native.MiguProvider)
                    ?.songsBySongId(ids, onBatch).orEmpty()
            },
            knownProvider = { it == LOCAL_SOURCE || com.github.mytv.music.data.native.NativeProviders.get(it) != null },
        )
    }

    private val _transfer = MutableStateFlow<TransferUi>(TransferUi.Idle)

    /** 从文件导入的进度；外壳按它挂导入预览面板。 */
    val transfer: StateFlow<TransferUi> = _transfer.asStateFlow()

    private val _platformImport = MutableStateFlow(PlatformImportUi())

    /** 登录成功后「把这些歌单导入成绑定歌单」的面板；外壳按它挂面板。 */
    val platformImport: StateFlow<PlatformImportUi> = _platformImport.asStateFlow()

    /** 正在跑的那次批量导入；关面板时取消剩下的。 */
    private var platformImportJob: Job? = null

    /**
     * 登录后要不要自动问「导入歌单」。只活在本进程：触发条件本身是「这个平台的 Cookie 从空变非空」，
     * 所以退出再登录不会重复问、换账号也不会问；要再问就在平台账号页的 ⋮ 里打开。
     */
    private val promptPlatformImportEnabled = ConcurrentHashMap<String, Boolean>()

    /** 导入完成（写了至少一个歌单，或整库备份合并成功）就加一；电视扫码网页据此显示「已导入」。 */
    private val _importDone = MutableStateFlow(0)
    val importDone: StateFlow<Int> = _importDone.asStateFlow()

    private var importJob: Job? = null

    /** 手机传来的整库备份正在合并：合并到一半不能取消。 */
    private var mergingLibrary = false

    /** 正在预览的文件：「重新换取」按它重算。 */
    private var importSource: ImportSource? = null

    private class ImportSource(
        val content: com.github.mytv.music.data.transfer.TransferContent,
        val fileName: String,
        val fromPhone: Boolean,
    )

    /**
     * 「用 myMusic 打开」/「分享到 myMusic」进来的文件（[ExternalFiles.read] 认出来的那三种）。
     * 音频和音源直接处理，歌单文件交给 [openImport] 那条既有的导入路。
     */
    fun openExternalFile(open: ExternalOpen) {
        when (open) {
            is ExternalOpen.Audio -> openAudioFiles(open.uris)
            is ExternalOpen.Playlist -> openImport(open.uri)
            is ExternalOpen.Source -> importSourceFile(open.uri)
        }
    }

    /**
     * 从外部打开的音频文件：逐个复制进应用私有目录、登记成本地歌（同一个文件只留一份），第一个起播、
     * 其余排进队列。哪个读不了就跳过，最后按结果给一句提示。
     */
    private fun openAudioFiles(uris: List<Uri>) {
        viewModelScope.launch {
            val songs = mutableListOf<com.github.mytv.music.data.Song>()
            var failed = 0
            for (uri in uris) {
                val opened = try {
                    app.localLibrary.addOpenedFile(uri)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    AppLog.w("LocalMusic", "打开外部音频失败：${error.message}")
                    failed++
                    null
                }
                if (opened != null) songs += opened.song
            }
            when {
                songs.isEmpty() -> message(if (failed > 0) "打不开这些音频文件" else "没有可播放的音频文件", error = true)
                else -> {
                    play(songs.first(), songs)
                    val extra = if (failed > 0) "，$failed 个读不了" else ""
                    message("已加入播放队列：${songs.size} 首$extra")
                }
            }
        }
    }

    /** 从外部打开的 .js 音源脚本：直接导入，提示里带上脚本自己的名字。 */
    private fun importSourceFile(uri: Uri) {
        viewModelScope.launch {
            val record = try {
                com.github.mytv.music.data.lx.LxSources.importLocalFile(uri)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                message("导入音源失败：${error.message.orEmpty()}", error = true)
                null
            } ?: return@launch
            message("已添加音源「${record.name}」")
        }
    }

    /** 从文件导入（系统文件选择器选的）：最多读 32MB，再按内容分流。 */
    fun openImport(uri: Uri) {
        importJob?.cancel()
        importJob = viewModelScope.launch {
            val context = getApplication<Application>()
            val name = withContext(Dispatchers.IO) { displayNameOf(uri) }
            val bytes = try {
                // readBounded 超限时返回 null，要让它传出去显示「文件太大」；不能在这里就当成读不出来
                withContext(Dispatchers.IO) {
                    val input = context.contentResolver.openInputStream(uri)
                        ?: throw java.io.IOException("无法读取所选文件")
                    input.use {
                        com.github.mytv.music.data.transfer.TransferReader.readBounded(
                            it,
                            com.github.mytv.music.data.transfer.TransferReader.MAX_FILE_BYTES,
                        )
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                message(error.message ?: "无法读取所选文件", error = true)
                return@launch
            }
            if (bytes == null) {
                message("文件太大（超过 32MB）", error = true)
                return@launch
            }
            handleImport(bytes, name, fromPhone = false)
        }
    }

    /** 电视扫码时手机传来的文件也走这里；立刻出「正在读取」，电视上扫码面板一收起导入面板就接上。 */
    fun openImport(bytes: ByteArray, displayName: String, fromPhone: Boolean = false) {
        importJob?.cancel()
        _transfer.value = TransferUi.Reading(displayName, "正在读取…", fromPhone)
        importJob = viewModelScope.launch { handleImport(bytes, displayName, fromPhone) }
    }

    private suspend fun handleImport(bytes: ByteArray, name: String, fromPhone: Boolean) {
        try {
            importContent(bytes, name, fromPhone)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            // 整库备份可能有几十 MB，电视盒子解析时很容易 OOM；不能让它把整个进程带走
            _transfer.value = TransferUi.Idle
            AppLog.w("Import", "导入文件失败：${error.javaClass.simpleName} ${error.message.orEmpty()}")
            message(
                if (error is OutOfMemoryError) {
                    "这个文件太大，设备内存放不下，请分成几个歌单文件再导入"
                } else {
                    error.message?.takeIf { it.isNotBlank() } ?: "导入失败（${error.javaClass.simpleName}）"
                },
                error = true,
            )
        }
    }

    private suspend fun importContent(bytes: ByteArray, name: String, fromPhone: Boolean) {
        val content = withContext(Dispatchers.Default) { com.github.mytv.music.data.transfer.TransferReader.read(bytes) }
        when (content) {
            // 整库备份照旧直接合并，提示一字不改
            is com.github.mytv.music.data.transfer.TransferContent.Library -> {
                _transfer.update { if (it is TransferUi.Reading) it.copy(step = "正在合并整库备份…") else it }
                mergingLibrary = true
                try {
                    // 整库备份可能有几十 MB：解码和写库都不能留在主线程，否则电视上直接 ANR
                    withContext(NonCancellable + Dispatchers.IO) {
                        if (app.sync.importText(content.text, SyncStrategy.Merge)) _importDone.update { it + 1 }
                    }
                } finally {
                    mergingLibrary = false
                    _transfer.value = TransferUi.Idle
                }
            }
            is com.github.mytv.music.data.transfer.TransferContent.Unsupported -> {
                _transfer.value = TransferUi.Idle
                message(content.message, error = true)
            }
            else -> {
                importSource = ImportSource(content, name, fromPhone)
                planImport()
            }
        }
    }

    private suspend fun planImport() {
        val source = importSource ?: return
        _transfer.value = TransferUi.Reading(source.fileName, "正在读取…", source.fromPhone)
        val plan = try {
            withContext(Dispatchers.IO) {
                playlistTransfer.plan(source.content, source.fileName, source.fromPhone) { step ->
                    _transfer.update { if (it is TransferUi.Reading) it.copy(step = step) else it }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            _transfer.value = TransferUi.Idle
            message("读取歌单失败：${error.message.orEmpty()}", error = true)
            return
        }
        _transfer.value = TransferUi.Preview(plan)
    }

    /** 咪咕有没换到的：再换一次。 */
    fun recheckImport() {
        if (_transfer.value !is TransferUi.Preview) return
        importJob?.cancel()
        importJob = viewModelScope.launch { planImport() }
    }

    /** 关掉预览 = 放弃这次导入；正在写库时不打断。 */
    fun dismissImport() {
        if (_transfer.value is TransferUi.Applying || mergingLibrary) return
        importJob?.cancel()
        importJob = null
        importSource = null
        _transfer.value = TransferUi.Idle
    }

    fun applyImport(choices: Map<String, com.github.mytv.music.data.transfer.ImportChoice>) {
        val plan = (_transfer.value as? TransferUi.Preview)?.plan ?: return
        _transfer.value = TransferUi.Applying(plan)
        importJob = launchPlaylistEdit {
            val result = try {
                withContext(Dispatchers.IO) { playlistTransfer.apply(plan, choices) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                com.github.mytv.music.data.transfer.ImportResult(0, 0, 0, 0, 1, firstError = error.message.orEmpty())
            }
            importSource = null
            _transfer.value = TransferUi.Idle
            if (result.lists > 0) {
                app.sync.onLocalChange()
                _importDone.update { it + 1 }
            }
            message(importResultText(result), error = result.lists == 0 && result.failed > 0)
        }
    }

    private fun displayNameOf(uri: Uri): String = runCatching {
        getApplication<Application>().contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty().ifBlank { "所选文件" }

    /** 导出面板打开时算一次：歌单名、各平台首数、文件名。[ids] 里的 `@favorites` 是我的收藏。 */
    suspend fun exportPreview(ids: List<String>): com.github.mytv.music.data.transfer.ExportPreview =
        withContext(Dispatchers.IO) { playlistTransfer.exportPreview(ids) }

    suspend fun exportFile(preview: com.github.mytv.music.data.transfer.ExportPreview): com.github.mytv.music.data.transfer.ExportFile =
        withContext(Dispatchers.IO) { playlistTransfer.exportFile(preview, appVersionLabel()) }

    private fun appVersionLabel(): String = runCatching {
        val context = getApplication<Application>()
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val code = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        "myMusic ${info.versionName} ($code)"
    }.getOrDefault("myMusic")

    /** 导入完的提示：「已导入 3 个歌单，共 298 首（12 首原来就在）」；有失败的写清几个失败。 */
    private fun importResultText(result: com.github.mytv.music.data.transfer.ImportResult): String = buildString {
        if (result.lists == 0) {
            append(if (result.failed > 0) "导入失败：${result.firstError}" else "没有导入任何歌单")
            return@buildString
        }
        if (result.failed > 0) {
            append("${result.lists} 个歌单导入了，${result.failed} 个失败：${result.firstError}")
            return@buildString
        }
        append("已导入 ${result.lists} 个歌单，共 ${result.added} 首")
        if (result.alreadyIn > 0) append("（${result.alreadyIn} 首原来就在）")
    }

    /** 系统分享：写进 cache/exports/（同时只留这一份）再走 FileProvider + ACTION_SEND，照 [exportLog] 的写法。 */
    fun shareExport(preview: com.github.mytv.music.data.transfer.ExportPreview) {
        viewModelScope.launch {
            val context = getApplication<Application>()
            val shared = runCatching {
                withContext(Dispatchers.IO) {
                    val file = exportFile(preview)
                    val dir = java.io.File(context.cacheDir, "exports")
                    dir.deleteRecursively()
                    dir.mkdirs()
                    val target = java.io.File(dir, file.fileName)
                    target.writeBytes(file.bytes)
                    file to androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
                }
            }.getOrElse { error ->
                if (error is CancellationException) throw error
                message("导出失败：${error.message.orEmpty()}", error = true)
                return@launch
            }
            val (file, uri) = shared
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = file.mime
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.fileName)
                clipData = android.content.ClipData.newRawUri(file.fileName, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching {
                context.startActivity(Intent.createChooser(intent, "分享歌单").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure { message("这台设备上没有能接收文件的应用", error = true) }
        }
    }

    /** 「保存到文件」：系统文件选择器建好的文档里写字节。 */
    fun saveExport(preview: com.github.mytv.music.data.transfer.ExportPreview, uri: Uri) {
        viewModelScope.launch {
            val context = getApplication<Application>()
            runCatching {
                withContext(Dispatchers.IO) {
                    val file = exportFile(preview)
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(file.bytes) }
                        ?: error("无法写入所选文件")
                    file
                }
            }.onSuccess { file ->
                // 一个歌单写名字，几个歌单写个数（标题「4 个歌单」套上书名号不通）
                val what = if (preview.lists.size == 1) "「${preview.title}」" else " ${preview.lists.size} 个歌单 "
                message("已导出$what· ${file.counts.kept} 首")
            }.onFailure { error ->
                if (error is CancellationException) throw error
                message("导出失败：${error.message.orEmpty()}", error = true)
            }
        }
    }

    fun syncProviderLabel(id: String): String = when (id) {
        "gist" -> "GitHub Gist"
        "gitee" -> "Gitee 代码片段"
        "webdav" -> "WebDAV"
        else -> id
    }

    // ---------- update ----------

    /**
     * 启动和回前台时检查更新。发现新版本只把状态停在 Available，由 [updatePrompt] 弹出更新弹窗等用户
     * 确认，不再自动下载：车机上自动下载完接着自动拉起安装器，装不上就把用户卡在一次失败的安装里。
     */
    private fun checkUpdatesInBackground() {
        lastUpdateAttemptAt = SystemClock.elapsedRealtime()
        viewModelScope.launch {
            app.update.check(manual = false)
        }
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            app.update.check(manual = true)
        }
    }

    /** 收起下载失败的提示，应用不再被它占着；下次复查发现同一版本会重新下载。 */
    fun dismissUpdate() = app.update.dismissUpdate()

    suspend fun checkForUpdatesNow(): UpdateUiState {
        app.update.check(manual = true)
        return app.update.state.value
    }

    /** 用户点过「暂不更新」的版本号；0 表示没有。只对同一个版本生效，重启进程后重新弹窗。 */
    private val _updatePromptPostponed = MutableStateFlow(0L)

    fun downloadUpdate() {
        when (updateState.value.phase) {
            UpdatePhase.Downloading, UpdatePhase.Verifying -> return
            // 已经下好就只负责安装；下载成功但安装失败的文件也留着，重试不重复下载。
            UpdatePhase.Ready, UpdatePhase.WaitingInstaller -> {
                installUpdate()
                return
            }
            UpdatePhase.Error -> {
                if (updateState.value.file != null) {
                    installUpdate()
                    return
                }
            }
            else -> Unit
        }
        updateDownloadJob?.cancel()
        updateDownloadJob = viewModelScope.launch { app.update.download() }
    }

    /**
     * 更新提示该长什么样：弹窗（等用户确认）/ 一条可点开的提醒（用户本次运行点过「暂不更新」）/ 不显示。
     * 弹窗和提醒都只在真有新版本时出现，下载、校验、安装过程中不占位置。
     */
    val updatePrompt: StateFlow<UpdatePrompt> =
        combine(updateState, _updatePromptPostponed) { state, postponed ->
            updatePromptFor(state.phase, state.info?.versionCode, postponed)
        }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UpdatePrompt.None)

    /** 弹窗里点「暂不更新」：本次运行不再弹同一个版本，改成底部一条可以点开的提醒。 */
    fun postponeUpdate() {
        _updatePromptPostponed.value = updateState.value.info?.versionCode ?: 0L
    }

    /** 点提醒条重新打开更新弹窗。 */
    fun reopenUpdatePrompt() {
        _updatePromptPostponed.value = 0L
    }

    fun installUpdate() {
        viewModelScope.launch { launchUpdateInstaller() }
    }

    /**
     * 通过 PackageInstaller 提交更新。需要授权时留给浮层卡片说明并让用户点过去；
     * 从授权设置返回后由 [onAppForeground] 重新检查并继续安装。
     */
    private suspend fun launchUpdateInstaller() {
        if (installLaunching) return
        val file = updateState.value.file ?: return
        installLaunching = true
        try {
            app.update.install(file)
            pendingUpdateInstall = false
        } finally {
            installLaunching = false
        }
    }

    fun openInstallPermission() {
        viewModelScope.launch {
            if (installPermissionAttempts++ < MAX_INSTALL_PERMISSION_ATTEMPTS) {
                // 回来时要再试一次安装；设置页打不开时 openInstallPermissionSettings 已转交系统安装器
                pendingUpdateInstall = app.update.openInstallPermissionSettings()
            } else {
                app.update.fallbackToSystemInstaller()
            }
        }
    }

    fun openReleasePage() = app.update.openReleasePage()

    fun clearUpdateError() = app.update.clearError()

    // ---------- equalizer ----------

    fun setEqualizerEnabled(enabled: Boolean) = app.equalizer.setEnabled(enabled)
    fun selectEqualizerPreset(id: String) = app.equalizer.selectPreset(id)
    fun setEqualizerBand(index: Int, db: Float) = app.equalizer.setBandLevel(index, db)
    fun resetEqualizer() = app.equalizer.resetFlat()
    fun saveEqualizerCustom() = app.equalizer.saveAsCustom()

    // ---------- misc ----------

    fun retryCharts() = refreshCharts()
    fun retryPlaylists() = refreshPlaylists()

    fun onAppForeground() {
        if (isTvLayout()) tvHasForegrounded = true
        tvInBackground = false
        allowBackgroundUntilForeground = false
        // 回到应用：照「独占播放」设置重新占音频焦点
        tvFocusRelaxedAt = 0L
        BackgroundFocus.restore()
        app.sync.syncIfStaleOnForeground()
        if (_settingsReady.value) viewModelScope.launch { syncSavedFloatingLyrics() }
        if (_settingsReady.value) PlaybackIslandService.sync(app, settingsState.value.playbackIslandMode)
        val update = updateState.value
        if (pendingUpdateInstall) {
            // 从“安装未知来源”设置页返回：授权了就继续，未授权仍留在权限卡片。
            pendingUpdateInstall = false
            if (app.update.canInstallPackages() && update.file != null) {
                viewModelScope.launch { launchUpdateInstaller() }
            }
        }
        // 安装会话失败时被系统安装器挡在前台，回到应用补一次“换系统安装器”的兜底安装；
        // 这次失败先按兜底处理，不再顺手重新检查更新，免得错误状态被复查覆盖。
        val fallbackResumed = app.update.resumeFallbackIfPending()
        // 没有待安装的更新时定期复查，发现新版本同样弹窗；上次失败也重试一次
        val phase = updateState.value.phase
        if (!fallbackResumed && (phase == UpdatePhase.Idle || phase == UpdatePhase.Error) &&
            SystemClock.elapsedRealtime() - lastUpdateAttemptAt > UPDATE_RECHECK_INTERVAL_MS
        ) {
            checkUpdatesInBackground()
        }
        resumeIfInterrupted()
    }

    /** 进入同步、音乐库或平台账号页面时拉取一次，避免两台设备停在不同版本。 */
    fun syncIfStaleOnScreen() {
        app.sync.syncIfStaleOnScreen()
    }

    /**
     * 电视上默认离开应用即暂停播放，避免回到桌面后还在响；手机和平板保留后台播放。
     * 设置 › 播放页 › 电视 › 后台播放打开后电视也一样：离开应用不暂停，通知栏、播放页都能停。
     *
     * [resumeOnReturn] 为真时记下「这不是用户自己要停的」，回到前台由 [resumeIfInterrupted] 接着放：
     * 电视上按 Home、被别的应用盖住都会走到这儿，音乐跟着人回来，不会因为屏保（有些电视的屏保就是
     * 别的应用拉起来的前台界面）弹一下就一直停着。退出应用（finish）不算，回前台不自动放。
     */
    fun onAppBackgrounded(resumeOnReturn: Boolean = true) {
        if (!isTvLayout()) return
        tvInBackground = true
        // 后台播放打开，或用户刚刚在退出弹窗里选择了后台播放：谁都不拦，音乐接着放。
        if (tvBackgroundAllowed()) {
            relaxFocusForBackground()
            return
        }
        if (resumeOnReturn && autoPlayOnLaunch && dormant != null) interruptedBySystem = true
        val player = controller?.takeIf { it.playWhenReady } ?: return
        interruptedBySystem = resumeOnReturn
        autoPauseInFlight = resumeOnReturn
        player.pause()
    }

    /**
     * 人正要离开应用（MainActivity 的 onUserLeaveHint / onStop）。允许后台播放时马上放开音频焦点，
     * 赶在桌面小窗视频之类申请焦点之前——等 [onAppBackgrounded] 那 600ms 的屏保判断就晚了，
     * 焦点一丢 ExoPlayer 自己就暂停了（issue #135：开了后台播放，按主页键还是停）。
     */
    fun onUserLeaving() {
        if (!isTvLayout() || !tvBackgroundAllowed()) return
        relaxFocusForBackground()
    }

    private fun tvBackgroundAllowed(): Boolean =
        settingsState.value.tvBackgroundPlay || allowBackgroundUntilForeground

    private fun relaxFocusForBackground() {
        if (!BackgroundFocus.relaxed.value) tvFocusRelaxedAt = SystemClock.elapsedRealtime()
        BackgroundFocus.relax()
    }

    /**
     * 放开焦点和别人抢焦点几乎同时发生时，焦点丢失可能先到一步，播放器已经自己暂停了：
     * 刚离开应用的这几秒里因为丢焦点停下的，等放开焦点生效后接着放。
     */
    private fun resumeAfterLeaveFocusRace() {
        val since = SystemClock.elapsedRealtime() - tvFocusRelaxedAt
        if (tvFocusRelaxedAt == 0L || since > LEAVE_FOCUS_RACE_MS || !BackgroundFocus.relaxed.value) return
        viewModelScope.launch {
            delay(LEAVE_FOCUS_SETTLE_MS)
            if (!BackgroundFocus.relaxed.value) return@launch
            val player = controller?.takeIf { it.mediaItemCount > 0 && !it.playWhenReady } ?: return@launch
            interruptedBySystem = false
            player.play()
        }
    }

    /** 本次退出保留下次回前台前的后台许可，也覆盖还在解析的启动续播。 */
    fun keepPlayingOnExit() {
        allowBackgroundUntilForeground = true
        if (isTvLayout()) relaxFocusForBackground()
    }

    /** 强制退出：取消待恢复任务、暂停并释放控制器，再停掉服务与通知。 */
    fun forceExit() {
        autoPlayOnLaunch = false
        autoPlayLaunchJob?.cancel()
        autoPlayLaunchJob = null
        resumeJob?.cancel()
        resumeJob = null
        resumeTarget = null
        allowBackgroundUntilForeground = false
        interruptedBySystem = false
        autoPauseInFlight = false
        tvFocusRelaxedAt = 0L
        BackgroundFocus.restore()
        controller?.pause()
        releasePlayer()
        if (!PlaybackService.stopNow()) {
            val context = getApplication<Application>()
            context.stopService(Intent(context, PlaybackService::class.java))
        }
    }

    /**
     * 被系统打断的播放回到前台时接着放：离开应用的自动暂停、屏保期间别的声音抢了焦点。
     * 用户自己按的暂停不接（[onPlayWhenReadyChanged] 已经清过账），睡眠定时、队列播完也不接。
     */
    private fun resumeIfInterrupted() {
        if (!interruptedBySystem) return
        interruptedBySystem = false
        if (!isTvLayout()) return
        val player = controller?.takeIf { it.mediaItemCount > 0 && !it.isPlaying } ?: return
        player.play()
    }

    private fun isTvLayout(): Boolean =
        getApplication<Application>().isTelevision() || settingsState.value.layoutMode == LayoutMode.Tv.name

    fun diagnostics(): String {
        val context = getApplication<Application>()
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        val code = when {
            info == null -> ""
            android.os.Build.VERSION.SDK_INT >= 28 -> info.longVersionCode.toString()
            else -> info.versionCode.toString()
        }
        val enabled = enabledProviders().joinToString("、") { it.name }
        val log = AppLog.snapshot()
        return buildString {
            appendLine("myMusic 诊断信息")
            appendLine("版本：${info?.versionName.orEmpty()} ($code)")
            appendLine("设备：${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            appendLine("Android：${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT})")
            appendLine("启用平台：$enabled")
            appendLine("汽水签名器：${signerStatus()}")
            appendLine("同步：${syncState.value.message.ifBlank { syncState.value.error.ifBlank { syncState.value.status.name } }}")
            appendLine("更新：${updateState.value.error.ifBlank { updateState.value.message.ifBlank { updateState.value.phase.name } }}")
            if (log.isEmpty()) {
                appendLine("运行日志：空")
            } else {
                appendLine("运行日志（${log.size} 条，最早 ${AppLog.timeOf(log.first())}）：")
                log.forEach { appendLine(it.format()) }
            }
            append("本信息不包含 Cookie、令牌或播放地址。")
        }
    }

    /**
     * 把运行日志写成文件并唤起系统分享。日志可能几百条，剪贴板不好使，
     * 走文件 + ACTION_SEND 才能整份带出去。
     */
    fun exportLog(): String {
        val context = getApplication<Application>()
        val text = AppLog.exportText()
        if (text.isBlank()) return "还没有日志"
        val dir = java.io.File(context.cacheDir, "logs").apply { mkdirs() }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT)
            .format(java.util.Date())
        val file = java.io.File(dir, "mymusic-$stamp.txt")
        runCatching { file.writeText(text) }.onFailure { return "写日志文件失败：${it.message}" }
        val uri = runCatching {
            androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull() ?: return "无法生成分享用的 content URI"
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_STREAM, uri)
            putExtra(android.content.Intent.EXTRA_SUBJECT, "myMusic 日志 $stamp")
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            android.content.Intent.createChooser(intent, "导出日志")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return "已导出 ${AppLog.snapshot().size} 条日志"
    }

    /** 诊断信息里的签名器状态：只说公共 / 自定义 / 关闭，不带地址和 Token。 */
    private fun signerStatus(): String = when {
        !settingsState.value.sodaSignerEnabled -> "已关闭"
        settingsState.value.sodaSignerUrl.isBlank() -> "SodaM 公共签名服务"
        else -> "自定义"
    }

    /** 加进歌单后提示里的“上传”：打开全局的上传面板。 */
    fun openUploadSheet(ids: List<String>) = app.localUploads.openSheet(ids)

    /**
     * 加进歌单后的那句提示：里面有只在本机的本地歌（同步连着、设置开着、哪个云端都还没有、也没在排队）时
     * 换成带“上传”的提示，否则照旧。
     */
    private fun addedMessage(text: String, added: List<Song>, report: EditReport = ::message) {
        val prompt = uploadPrompt(text, added)
        if (prompt != null) _events.tryEmit(prompt) else report(text, false)
    }

    private fun uploadPrompt(text: String, added: List<Song>): UiEvent.UploadPrompt? {
        // 没有本地歌就不碰本地音乐库（它是懒加载的）
        if (added.none { it.source == LOCAL_SOURCE }) return null
        val library = app.localLibrary
        val index = library.index.value
        val queue = app.localUploads.state.value
        val ids = LocalUploadRules.promptFor(
            songs = added,
            enabled = library.prefs.value.uploadPrompt,
            syncConnected = app.sync.state.value.account != null,
            onDevice = { index.byId[it]?.onDevice == true },
            hasReadyCopy = { id ->
                LocalUploadRules.hasAnyReadyCopy(index.remotes[id].orEmpty()) || queue.find(id).any { !it.item.stage.terminal }
            },
        )
        if (ids.isEmpty()) return null
        return UiEvent.UploadPrompt(LocalUploadRules.promptText(text, added.size, ids.size), ids)
    }

    private fun message(text: String, error: Boolean = false) {
        if (error) base.value = base.value.copy(error = text) else _events.tryEmit(UiEvent.Message(text))
    }

    override fun onCleared() {
        app.sync.onBoundPlaylistsStale = null
        mediaOutputRoute.close()
        runCatching { connectivityManager?.unregisterNetworkCallback(qualityNetworkCallback) }
        lyricon.destroy()
        superLyric?.destroy()
        flymeLyrics.detach()
        progressJob?.cancel()
        aggregateSearchJob?.cancel()
        collectionSearchJob?.cancel()
        searchSuggestJob?.cancel()
        hotSearchJob?.cancel()
        app.update.cancelDownload()
        controllerFuture?.cancel(true)
        controller?.release()
        super.onCleared()
    }

    private data class CachedCharts(
        val at: Long,
        val charts: List<TopList>,
        val featuredSongs: List<Song>,
        val hotSongs: List<Song>,
        val error: String,
    )

    private data class CachedRecommendations(val at: Long, val items: List<Playlist>)
    private data class CachedCategory(val at: Long, val items: List<Playlist>)

    private companion object {
        const val QUALITY_URL_TTL_MS = 3 * 60_000L
        const val QUALITY_READY_TIMEOUT_MS = 8_000L
        const val BROWSE_CACHE_MS = 10L * 60 * 1000
        const val SEARCH_SUGGEST_DEBOUNCE_MS = 250L
        const val SEARCH_SUGGEST_TIMEOUT_MS = 3_000L
        const val MAX_SEARCH_SUGGESTIONS = 8
        const val MAX_HOT_KEYWORDS = 10
        const val HOT_KEYWORDS_TTL_MS = 30L * 60 * 1000

        /** 聚合分类按来源分页时每页条数，与单源分类页保持一致。 */
        const val AGGREGATE_CATEGORY_PAGE_SIZE = 30

        /**
         * 云听电台。直播和当天回听只存在于云听自己，别的平台没有对应录音：
         * 播放、换源、续播、下载都只许走它，不自动匹配、不洛雪兜底。
         */
        const val YUNTING_SOURCE = "yunting"
        const val SODA_SOURCE = "soda"

        /** 授权页最多打开两次还装不上，就认定这台设备走不通那条路，转系统安装器兜底。 */
        const val MAX_INSTALL_PERMISSION_ATTEMPTS = 2

        /**
         * 下载时这些状态码说明这条取流地址本身失效了（签名地址过期、CDN 换了节点、
         * 账号换过），不是这首歌不能下：重新取一遍地址再试一次。
         */
        val STREAM_RETRY_CODES = setOf(401, 403, 404, 410)

        /** 下载/缓存直出时的读写块大小。 */
        private const val COPY_BUFFER_BYTES = 64 * 1024

        /** 边听边存记住多少首试过的歌，超过就清空重记。 */
        const val AUTO_SAVE_MEMORY = 500

        /**
         * 取流地址被 CDN 拒绝。抛出来让下载逻辑清掉缓存重新取流，别把原始状态码直接
         * 当成交给用户的错误——「下载失败：403 Forbidden」对用户没有任何可操作的线索。
         */
        class StreamRejected(val code: Int, message: String) : Exception("$code $message")

        /** 播放清单的后缀：这些文件是给播放器读的，不是音频本身，不能当下载结果。 */
        val PLAYLIST_EXTENSIONS = setOf("m3u8", "m3u")

        /**
         * 切歌时必须重新走一遍解析的来源：这些平台列表里给的 url 不是能直接放的流。
         * 见 [preferredSong]——不清掉 url，onMediaItemTransition 会把它当成已有地址直接放。
         * 汽水可能要签名/解密，Apple 列表 url 是试听片段，酷狗/酷我要按账号权益重新选档；
         * 云听的直播/回听地址带签发时刻的令牌，队列里放久了会失效，同样要现取现放。
         * Spotify 整曲的清单和 Widevine 凭据都只在内存里，应用重启后必须重新取。
         */
        val NEEDS_RESOLVE_ON_SWITCH = setOf("soda", "apple", "spotify", "kugou", "kuwo", YUNTING_SOURCE)

        /** 听歌模式队列剩这么多首时开始续取，避免放到最后一首才去请求。 */
        const val FEED_EXTEND_THRESHOLD = 3

        /** 权重连点后等这么久再重取，只保留最后一次选择。 */
        const val AGGREGATE_WEIGHT_DEBOUNCE_MS = 500L

        /** 「随便听听」最多试几个模式，避免一个都出不了歌时连打太多请求。 */
        const val QUICK_LISTEN_TRIES = 3

        /** 听歌模式队列的标记，写在 Song.extra 里。 */
        const val FEED_MARK = LISTENING_FEED_MARK
        private const val AGGREGATE_QUEUE_ID_PREFIX = "roam:"

        const val CONTROLLER_TIMEOUT_MS = 5_000L

        /** 队列变动后停这么久再落盘，连续改队列（听歌模式续一批、批量加入）只写一次。 */
        const val QUEUE_SAVE_DEBOUNCE_MS = 1_000L

        /** 点歌后等这么久核对播放器里是不是换成了这份队列（命令经会话转发，没装上就补一次）。 */
        const val QUEUE_APPLY_CHECK_MS = 2_000L

        /** 第一遍没对上时再等一会儿：会话把播放器状态推回控制器本身就有延迟。 */
        const val QUEUE_APPLY_RECHECK_MS = 800L

        /** 进度循环 100ms 一圈：歌词换行、系统媒体条和进度条都靠它，越密跟得越紧。100 圈（10 秒）存一次位置。 */
        const val PROGRESS_TICK_MS = 100L
        const val CURSOR_SAVE_TICKS = 100
        /** 听歌计时累计这么久才落一次盘（福利中心任务用）。 */
        const val LISTEN_FLUSH_MS = 10_000L
        /** 单个 tick 最多认这么多时长：拖进度条刷不出任务进度。 */
        const val LISTEN_DELTA_CAP_MS = 500L

        /** 交叉淡化预解析失败后隔这么久再试。 */
        const val PREFETCH_RETRY_MS = 4_000L

        /**
         * 账号资料最多试几次、每次隔多久：各平台的用户信息接口偶发超时/风控，
         * 失败一次就再也不显示太亏，但也不能没完没了地重试。
         */
        const val ACCOUNT_INFO_ATTEMPTS = 3
        const val ACCOUNT_INFO_RETRY_MS = 1_500L

        /** 播放器新报的进度和本地外推差这么多才重新对齐，避免把正常的会话推送误差变成跳变。 */
        const val POSITION_RESYNC_MS = 300L

        /** 播放器和 current 对不上时进度最多停这么多拍（每拍 PROGRESS_TICK_MS），再对不上就照常走，不会一直卡住。 */
        const val MISMATCH_HOLD_TICKS = 15

        /** 继续播放最多往后试几首、总共等多久：系统要求前台服务 10 秒内起来，留一点取源余量。 */
        const val RESUME_TRIES = 3
        const val RESUME_TIMEOUT_MS = 12_000L

        /** 放开音频焦点后这么久之内因丢焦点停下的，算抢焦点赛跑输了，补播。 */
        const val LEAVE_FOCUS_RACE_MS = 5_000L

        /** 补播前等放开焦点在服务里生效（设置流在主线程下一轮才收到）。 */
        const val LEAVE_FOCUS_SETTLE_MS = 300L

        /** 组件的广播接收器最多等播放开始这么久。 */
        const val WIDGET_START_TIMEOUT_MS = 8_000L
        val LINK_PATTERN = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    }
}

private const val AUTO_MATCH_TIMEOUT_MS = 8_000L
/** 洛雪补配平台变体的总时限：并发跑各平台，宁可少配两个也别让换源卡太久。 */
private const val LX_EXPAND_TIMEOUT_MS = 10_000L
/** 「按顺序」逐个平台补配试流的总时限；超时就用正常解析，别让起播卡住。 */
private const val PRIORITY_ORDER_TIMEOUT_MS = 15_000L
/** 洛雪脚本认识的平台（本地除外），补配变体时按这个顺序试。 */
private val LX_SCRIPT_PROVIDERS = LxPlatform.labels.keys.mapNotNull(LxPlatform::providerId).filter { it != LOCAL_SOURCE }
private const val MAX_UNPLAYABLE_SKIPS = 10

/** 直播断流重连：一分钟内最多重连两次，再断就停下留提示，免得一直重试。 */
private const val LIVE_RETRY_WINDOW_MS = 60_000L
private const val MAX_LIVE_RETRIES = 2

/** 回前台复查更新的最小间隔；启动时无论如何都会查一次。 */
private const val UPDATE_RECHECK_INTERVAL_MS = 30L * 60 * 1000

/** 扫码登录的轮询窗口：要盖住二维码自己的有效期（实测 3～5 分钟），否则后到的扫码没人接。 */
private const val QR_POLL_WINDOW_MS = 310_000L

private fun RepeatMode.toPlayerRepeatMode(): Int = when (this) {
    RepeatMode.Off -> Player.REPEAT_MODE_OFF
    RepeatMode.All -> Player.REPEAT_MODE_ALL
    RepeatMode.One -> Player.REPEAT_MODE_ONE
}

private fun Int.toRepeatMode(): RepeatMode = when (this) {
    Player.REPEAT_MODE_ONE -> RepeatMode.One
    Player.REPEAT_MODE_ALL -> RepeatMode.All
    else -> RepeatMode.Off
}

/**
 * 播放器还空着（休眠）时「下一首 / 上一首」该接第几首：到队列头尾时循环开着就回绕，
 * 不循环返回 null（界面提示已经到头了）。[index] 越界时按边界算。
 */
internal fun dormantTargetIndex(index: Int, size: Int, forward: Boolean, repeat: RepeatMode): Int? {
    if (size <= 0) return null
    val current = index.coerceIn(0, size - 1)
    val target = if (forward) current + 1 else current - 1
    if (target in 0 until size) return target
    return if (repeat != RepeatMode.Off) (target + size) % size else null
}

/**
 * “下一首播放”要把第 [from] 首挪到哪一位（播放器 moveMediaItem 的 newIndex，即挪完后的位置）。
 * 当前是第 [current] 首；本来就是当前或下一首、或者越界时返回 null。
 */
internal fun queueMoveNextTarget(from: Int, current: Int, size: Int): Int? {
    if (from !in 0 until size || current !in 0 until size) return null
    if (from == current || from == current + 1) return null
    // 从前面挪走后当前这首退到 current - 1，插到它后面正好是 current
    return if (from < current) current else current + 1
}

/** 队列里第 [index] 首能不能移出：越界或者就是正在放的第 [current] 首都不行。 */
internal fun queueRemovalAllowed(index: Int, current: Int, size: Int): Boolean = index in 0 until size && index != current

/** 撤销移出时插回哪一位：原位置还在就是原位置，队列变短了接在末尾。 */
internal fun queueRestoreAt(index: Int, size: Int): Int = index.coerceIn(0, size)

/** “下一首播放”插入一首不在队列里的歌：插到当前第 [current] 首后面；当前位置无效时接在队尾。 */
internal fun queueInsertNextAt(current: Int, size: Int): Int = if (current in 0 until size) current + 1 else size

/** 收藏写平台时优先用歌曲原本所属的平台，实际取流源只负责播放。 */
internal fun favoriteSourceSong(song: Song, currentSong: Song?, primarySong: Song?): Song =
    if (currentSong?.key == song.key && primarySong != null) primarySong else song

internal fun isFavoriteForCurrentPlayback(
    song: Song,
    currentSong: Song?,
    primarySong: Song?,
    favoriteKeys: Set<String>,
): Boolean = favoriteSourceSong(song, currentSong, primarySong).key in favoriteKeys

/** 和 Player.moveMediaItem 同样的语义：先取出 [from]，再插到 [to]。 */
internal fun <T> List<T>.moved(from: Int, to: Int): List<T> = toMutableList().apply { add(to, removeAt(from)) }

private val SavedSongJson = Json { ignoreUnknownKeys = true }

fun SavedSong.song(json: Json = SavedSongJson) = json.decodeFromString<Song>(payload)
fun DownloadRecord.song(json: Json = SavedSongJson) = json.decodeFromString<Song>(payload)

internal fun AppSettings.toAppearance() = Appearance(
    theme = theme,
    layout = LayoutMode.entries.find { it.name == layoutMode } ?: LayoutMode.Auto,
    colorSource = ColorSource.entries.find { it.name == colorSource } ?: ColorSource.Cover,
    customSeed = customSeed,
    browseStyle = SchemeStyle.entries.find { it.name == browseStyle } ?: SchemeStyle.TonalSpot,
    playerStyle = SchemeStyle.entries.find { it.name == playerStyle } ?: SchemeStyle.Vibrant,
    contrast = contrast,
    interfaceScale = interfaceScale.coerceIn(INTERFACE_SCALE_RANGE),
    fontScale = FontScale.of(fontScale),
    amoled = amoled,
    blur = BlurMode.entries.find { it.name == blurMode } ?: BlurMode.Auto,
    reduceMotion = reduceMotion,
    hapticStrength = hapticStrength,
    lastSeed = lastSeed,
)

/** 下载封面按最高档取地址（现成档位最大 800）：列表里的缩略图只有 240，存下来别的播放器看会糊。 */
private const val COVER_DOWNLOAD_PX = 800

/** 批量存封面时每批并发的歌数：太多会把图床打成限流。 */
private const val COVER_BATCH = 3

/** 从分享链接的域名猜所属平台，返回 provider id，猜不出返回空串。 */
internal fun linkProviderId(link: String): String {
    val lower = link.lowercase()
    return when {
        "163.com" in lower || "163cn.tv" in lower -> "netease"
        "5sing" in lower -> "fivesing"
        "qq.com" in lower -> "qq"
        "kugou" in lower -> "kugou"
        "kuwo" in lower -> "kuwo"
        "migu" in lower -> "migu"
        "bilibili" in lower || "b23.tv" in lower -> "bilibili"
        "apple.com" in lower -> "apple"
        "joox" in lower -> "joox"
        "91q.com" in lower -> "qianqian"
        "qishui.com" in lower -> "soda"
        else -> ""
    }
}

/** 边听边存：在线播放至少听满 20 秒（短歌播到一半）才自动保存。 */
internal fun autoSaveThresholdMs(durationMs: Long): Long =
    if (durationMs > 0) minOf(20_000L, durationMs / 2) else 20_000L
