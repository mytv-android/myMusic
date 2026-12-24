package com.github.mytv.music.playback

import com.github.mytv.music.playback.karaoke.Karaoke
import androidx.media3.common.PlaybackParameters
import com.github.mytv.music.AppLog
import com.github.mytv.music.data.AudioOutputMode
import com.github.mytv.music.data.native.MHubTls
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DrmSessionManager
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.ConcatenatingMediaSource2
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import com.google.common.collect.ImmutableList
import androidx.media3.session.MediaButtonReceiver
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionResult
import android.os.Bundle
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.ape.ApeExtractorsFactory
import com.github.mytv.music.R
import com.github.mytv.music.overlay.PlaybackIslandService
import com.github.mytv.music.data.native.YUNTING_LIVE_HOST
import com.github.mytv.music.overlay.FloatingLyricsService
import com.github.mytv.music.ui.theme.isTelevision
import com.github.mytv.music.widget.WidgetLinks
import com.github.mytv.music.widget.WidgetTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var equalizer: EqualizerController? = null
    // 播放线程上的格式回调要判断「这一路是不是当前会话播放器」，跨线程读写必须可见
    @Volatile
    private var player: ExoPlayer? = null
    private var crossfade: CrossfadeController? = null
    private var buttonStateJob: Job? = null
    private var audioFocusJob: Job? = null
    private var audioOutputJob: Job? = null
    private var karaokeJob: Job? = null
    private var playbackSpeedJob: Job? = null
    private var sessionLyricsJob: Job? = null
    private var flymeLyrics: FlymeStatusBarLyrics? = null
    /** 当前倍速；换主播放器时按这个值补写（预载那一路是按旧设置起的）。 */
    @Volatile
    private var playbackSpeed = PlaybackSpeed.DEFAULT
    /** 音频输出方式；每次格式协商（换歌、换源、换解码器）现读，见 [RhythmAudioSink.getFormatSupport]。 */
    @Volatile
    private var audioOutputMode = AudioOutputMode.Auto
    private var advertisedFavoriteCommand: SessionCommand? = null
    private val notificationActions by lazy { MediaCardNotificationActions(this) }
    /** 两路播放器各自的过渡效果参数（低通 / 高通 / 回声），和音频线程共享。 */
    private val crossfadeParams = arrayOf(CrossfadeParams(), CrossfadeParams())
    private lateinit var mediaSourceFactory: MediaSource.Factory
    private val handler = Handler(Looper.getMainLooper())
    private val foregroundGuard = Runnable { ensureForegroundOrStop() }

    override fun onCreate() {
        super.onCreate()
        running = java.lang.ref.WeakReference(this)
        val app = application as? MyMusicApp
        // 不设置的话媒体通知会用 Media3 自带的小图标（一个圈里的播放键），和品牌图标对不上
        val mediaNotificationProvider = object : DefaultMediaNotificationProvider(this) {
            override fun addNotificationActions(
                session: MediaSession,
                mediaButtons: ImmutableList<CommandButton>,
                builder: NotificationCompat.Builder,
                actionFactory: MediaNotification.ActionFactory,
            ): IntArray = super.addNotificationActions(
                session, mediaButtons, builder,
                object : MediaNotification.ActionFactory by actionFactory {
                    override fun createCustomActionFromCustomCommandButton(
                        session: MediaSession, button: CommandButton,
                    ): NotificationCompat.Action {
                        val action = actionFactory.createCustomActionFromCustomCommandButton(session, button)
                        return NotificationCompat.Action.Builder(action.iconCompat, action.title,
                            notificationActions.pendingIntent(session.id, requireNotNull(button.sessionCommand))).build()
                    }
                },
            )
        }.apply { setSmallIcon(R.drawable.ic_stat_mymusic) }
        flymeLyrics = app?.flymeStatusBarLyrics
        setMediaNotificationProvider(flymeLyrics?.wrap(mediaNotificationProvider) ?: mediaNotificationProvider)
        val cache = app?.mediaCache
        // 冷启动竞态：媒体按键 / 续播可以在设置流首帧到达前把服务拉起来，那时候
        // AppleSession 还是空的，授权会白跑一次。先主动取一次。
        app?.appScope?.let { AppleSession.refreshAsync(app.settings, it) }
        // Apple Music 整曲是 Widevine 加密的 HLS，交给设备自带的 CDM 解。
        // 只有带 DrmConfiguration 的 MediaItem 才走这套，其余源原样播放。
        //
        // 每个 MediaItem 单独建一个 session manager：adamId / PSSH 必须按曲目绑进回调里，
        // 而 ExoMediaDrm.KeyRequest.getLicenseServerUrl() 拿到的是 CDM 从 PSSH 解出来的默认
        // 授权地址（Apple 的 PSSH 里没有），是空的，搭在 licenseUri 上的参数到不了回调。
        // 按 licenseUri 缓存，换歌不重复建。
        val drmManagers = mutableMapOf<String, DrmSessionManager>()
        val drmLock = Any()
        val drmInfoLogged = java.util.concurrent.atomic.AtomicBoolean(false)
        // 本地歌的 WebDAV 副本要带认证和证书钉住：按地址把 WebDAV 服务器下面的请求交给它自己的客户端，
        // 其余原样走默认工厂。包在缓存里面，云端副本和在线歌一样进播放缓存，但不会存进“下载”
        //
        // music.op.wiki 的音频要绕过证书校验（它的证书链在部分系统上不被信任），按域名把这两个
        // 主机的地址交给 OkHttp，别的源照旧走系统默认那套。见 MHubTls。
        // 最外面再包一层 B 站 CDN 的防盗链：ExoPlayer 默认那把 UA 会被 *.bilivideo.com 403，
        // 取流拿到的地址自己放不出来。见 BilibiliCdnFactory。
        // 汽水边下边解的增长文件要先拦下来：没下到的区域要阻塞等待，普通 FileDataSource 会直接 EOF
        val upstream = SodaStreamDataSourceFactory(
            fallback = app?.streamDataSourceFactory
                ?: BilibiliCdnFactory(fallback = MHubTls.RoutingFactory(fallback = playbackDefaultDataSourceFactory(this))),
        )
        val baseFactory = DefaultMediaSourceFactory(
                cache?.let {
                    val direct = upstream
                    LiveBypassDataSourceFactory(
                        // 磁盘满/缓存写失败时丢掉缓存直接在线读，不能让播放跟着报错
                        cached = CacheDataSource.Factory()
                            .setCache(it)
                            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                            .setUpstreamDataSourceFactory(direct),
                        direct = direct,
                        isLive = { uri ->
                            val host = uri.host.orEmpty()
                            // 本机文件（本地音乐的 content://、下载的 file://）直接读：
                            // 走缓存只会把文件再抄一份进播放缓存，还挤掉在线歌曲的缓存
                            uri.scheme == "content" || uri.scheme == "file" ||
                                host == YUNTING_LIVE_HOST || (host.endsWith(".radio.cn") && uri.path.orEmpty().endsWith(".m3u8"))
                        },
                        cacheEnabled = { PlaybackCachePolicy.enabled },
                    )
                } ?: upstream,
                ApeExtractorsFactory(DefaultExtractorsFactory()),
            ).setDrmSessionManagerProvider { mediaItem ->
                val drm = mediaItem.localConfiguration?.drmConfiguration
                if (drm?.scheme != C.WIDEVINE_UUID) return@setDrmSessionManagerProvider DrmSessionManager.DRM_UNSUPPORTED
                val uri = drm.licenseUri?.toString().orEmpty()
                if (drmInfoLogged.compareAndSet(false, true)) logDrmInfo()
                synchronized(drmLock) {
                    drmManagers.getOrPut(uri) {
                        if (SpotifyWidevineDrmCallback.isSpotifyLicenseUri(uri)) {
                            // Spotify 整曲：凭据由 provider 取流时写进 SpotifyDrmSession，
                            // 这里只按曲目建会话管理器（同一首重放不重复建）。
                            val trackId = SpotifyWidevineDrmCallback.trackIdFrom(uri)
                            AppLog.i("PlaybackDrm", "建 Spotify Widevine session manager track=$trackId")
                            DefaultDrmSessionManager.Builder()
                                .setMultiSession(true)
                                .setUuidAndExoMediaDrmProvider(
                                    C.WIDEVINE_UUID,
                                    SpotifyWidevineDrmCallback.MEDIA_DRM_PROVIDER,
                                )
                                .build(SpotifyWidevineDrmCallback(trackId))
                        } else {
                            val params = AppleWidevineDrmCallback.parseQuery(uri)
                            AppLog.i(
                                "PlaybackDrm",
                                "建 Widevine session manager adamId=${params["adamId"]} pssh=${params["pssh"]?.length ?: 0}B",
                            )
                            DefaultDrmSessionManager.Builder()
                                // 清单里两把 key 各保各的段：默认 key 保开头 30s 左右，轮换 key
                                // 保正片。过界时两把 key 要同时在，所以开多会话。
                                .setMultiSession(true)
                                // 安全解码器、L1 拿不到证书退 L3，详见 WidevineMediaDrm
                                .setUuidAndExoMediaDrmProvider(
                                    C.WIDEVINE_UUID,
                                    WidevineMediaDrm.PROVIDER,
                                )
                                .build(
                                    AppleWidevineDrmCallback(
                                        cookieProvider = { AppleSession.cookie },
                                        adamId = params["adamId"].orEmpty(),
                                        pssh = params["pssh"].orEmpty(),
                                        isLibrary = params["library"] == "1",
                                    ),
                                )
                        }
                    }
                }
            }
        mediaSourceFactory = AppleIntroMediaSourceFactory(baseFactory)
        // 伴唱的本机分离 / 伴奏版要另起解码器读同一首，用同一套数据源
        com.github.mytv.music.playback.karaoke.KaraokeSources.mediaSourceFactory = mediaSourceFactory
        val primary = newPlayer(SOURCE_PRIMARY)
        // 音频焦点不在这里定：等设置流到了再按「独占播放」申请（见 observeExclusivePlayback）。
        // 默认开的用户马上就申请；关掉的用户启动时不会先抢走别的应用的声音再放开。
        player = primary
        equalizer = app?.equalizer
        equalizer?.let { controller -> attachEqualizer(primary, controller) }
        app?.sleepTimer?.attach(primary)
        app?.let {
            crossfade = CrossfadeController(it, ::newPlayer, crossfadeParams) { next, slot -> promoteTo(next, slot) }
                .also { controller -> controller.attach(primary) }
        }
        // 通知栏卡片、锁屏和系统媒体面板点一下要能回到播放页；不给内容意图的话点了没反应
        val openPlayer = PendingIntent.getActivity(
            this,
            OPEN_PLAYER_REQUEST,
            WidgetLinks.intent(this, WidgetTarget.Player),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        session = MediaSession.Builder(this, primary)
            .setCallback(ResumptionCallback())
            .setSessionActivity(openPlayer)
            .build()
        startButtonStateUpdates(app)
        observeExclusivePlayback(app)
        observeAudioOutputMode(app)
        observeKaraokeKey(app)
        observePlaybackSpeed(app)
        observeSessionLyrics(app)
    }

    /**
     * 第三方 TV 桌面（issue #163）通过 MediaSession extras 读当前曲目的同步歌词：
     * 当前曲目和歌词对得上且歌词能同步解析时，按标准 LRC 发布原文（有译文时另附译文）；
     * 切歌但新歌词还没回来，或歌词不同步/为空时清空 extras，避免残留上一首。
     */
    private fun observeSessionLyrics(app: MyMusicApp?) {
        if (app == null) return
        sessionLyricsJob = app.appScope.launch {
            val model = app.musicViewModel
            model.state
                .map { state ->
                    val key = state.current?.key.orEmpty()
                    key to if (key.isNotEmpty() && state.lyricsKey == key) state.lyrics else ""
                }
                .distinctUntilChanged()
                .collectLatest { (_, raw) ->
                    // 解析可能比对歌词流繁琐，放默认调度器，别占主线程
                    val extras = if (raw.isBlank()) {
                        emptyMap()
                    } else {
                        withContext(Dispatchers.Default) { SessionLyrics.extras(raw) }
                    }
                    val bundle = Bundle()
                    extras.forEach { (key, value) -> bundle.putString(key, value) }
                    session?.setSessionExtras(bundle)
                }
        }
    }

    /** 倍速：改完下一帧就生效。伴唱的升降调是同一组参数，写回时一起带上，不能把调子抹掉。 */
    private fun observePlaybackSpeed(app: MyMusicApp?) {
        if (app == null) return
        playbackSpeedJob = app.appScope.launch {
            app.settings.state.map { it.playbackSpeed }.distinctUntilChanged().collect { speed ->
                playbackSpeed = speed
                player?.let { applyPlaybackSpeed(it, speed) }
            }
        }
    }

    private fun applyPlaybackSpeed(exo: ExoPlayer, speed: Float) {
        if (exo.playbackParameters.speed == speed) return
        exo.playbackParameters = PlaybackParameters(speed, exo.playbackParameters.pitch)
    }

    /** 伴唱的升降调：Sonic 变音高不变速；只管当前这首，换歌时 [Karaoke] 自己归零。 */
    private fun observeKaraokeKey(app: MyMusicApp?) {
        if (app == null) return
        karaokeJob = app.appScope.launch {
            Karaoke.state.map { it.keyShift }.distinctUntilChanged().collect { semitones ->
                val exo = player ?: return@collect
                val pitch = Karaoke.pitchFor(semitones)
                if (exo.playbackParameters.pitch != pitch) {
                    exo.playbackParameters = PlaybackParameters(exo.playbackParameters.speed, pitch)
                }
            }
        }
    }

    /**
     * 独占播放开关：关掉后不再申请系统音频焦点，游戏、短视频抢焦点时播放器不会被暂停。
     * 播放器建出来时都不带焦点（见 [newPlayer]），这里按设置申请或放开。
     */
    private fun observeExclusivePlayback(app: MyMusicApp?) {
        if (app == null) return
        audioFocusJob = app.appScope.launch {
            // 电视后台播放期间暂时不占焦点，见 BackgroundFocus
            combine(app.settings.state.map { it.exclusivePlayback }, BackgroundFocus.relaxed) { exclusive, relaxed ->
                exclusive && !relaxed
            }
                .distinctUntilChanged()
                .collect { exclusive -> player?.setAudioAttributes(MEDIA_ATTRIBUTES, exclusive) }
        }
    }

    /**
     * 音频输出方式：只更新这里记的值。真正生效在格式协商时——渲染器每换一首 / 换一个流都会
     * 重新问一遍 [RhythmAudioSink]，所以改完在下一首（或重新起播）按新模式走，不用重建播放器。
     */
    private fun observeAudioOutputMode(app: MyMusicApp?) {
        if (app == null) return
        audioOutputJob = app.appScope.launch {
            app.settings.state
                .map { it.audioOutputMode }
                .distinctUntilChanged()
                .collect { audioOutputMode = it }
        }
    }

    /** 真机上 4003 的排查线索：L1 设备会要求硬件安全解码器。每个属性单独取，某个不支持不影响其它几项。 */
    private fun logDrmInfo() {
        val secureAac = AppleWidevineDrmCallback.hasSecureDecoder("audio/mp4a-latm")
        runCatching {
            val md = androidx.media3.exoplayer.drm.FrameworkMediaDrm.newInstance(C.WIDEVINE_UUID)
            try {
                fun prop(name: String) = runCatching {
                    md.getPropertyString(name)
                }.getOrElse { "<${it.message?.take(40)}>" }
                AppLog.i(
                    "PlaybackDrm",
                    "CDM vendor=${prop("vendor")} version=${prop("version")} level=${prop("securityLevel")} " +
                        "安全AAC解码器=$secureAac",
                )
            } finally {
                md.release()
            }
        }.onFailure { AppLog.w("PlaybackDrm", "CDM 信息读取失败: ${it.message}") }
    }

    /**
     * 每个播放器都按同一套配置建：随机顺序、节拍分析的换歌通知、缓存 / 换源 / DRM 都一致。
     * [source] 决定哪一路的音频可以喂给律动分析——同时有两路在解时只能认当前出声的那一路。
     */
    private fun newPlayer(source: Int): ExoPlayer {
        val app = application as? MyMusicApp
        val builder = ExoPlayer.Builder(this).setAudioAttributes(
            MEDIA_ATTRIBUTES,
            // 预载的下一首不抢音频焦点：两路都申请的话，后起的那一路会把正在放的那一路暂停。
            // 换主播放器时由 CrossfadeController 等上一首放开焦点后再打开。
            false,
        ).setHandleAudioBecomingNoisy(true)
            // 息屏后在线播放也要保持网络和 CPU，避免 Wi-Fi 休眠导致卡住
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setMediaSourceFactory(mediaSourceFactory)
        app?.let {
            builder.setRenderersFactory(
                // FLAC 统一用内嵌的 libFLAC，绕开厂商 24 位解码器的卡死/静音；其它格式不受影响
                RhythmRenderersFactory(
                    this,
                    it.rhythmAnalyzer,
                    source,
                    crossfadeParams[source],
                    modeProvider = { audioOutputMode },
                ).apply { setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER) },
            )
        }
        val created = builder.build()
        // 随机顺序跟着队列改动走：随机时“下一首播放”照样下一首放，解析完换地址也不会跳到别的歌
        created.setShuffleOrder(QueueShuffleOrder())
        created.addListener(object : Player.Listener {
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                // 打开随机时从正在放的这首重新打乱；不然它可能排在随机顺序中间，不循环时排在它前面的就轮不到了
                if (shuffleModeEnabled) {
                    created.setShuffleOrder(QueueShuffleOrder().cloneAndSet(created.mediaItemCount, created.currentMediaItemIndex))
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // 换歌后解码器还没报上新的格式，先撤掉上一首的实际音质，界面退回元数据
                if (created === player) AudioFormatStatus.publish(null)
                // 伴唱：人声轨按每一路正在放的歌认；升降调跟着会话播放器的当前歌归零
                Karaoke.onSlotMedia(source, mediaItem?.mediaId)
                if (created === player) {
                    com.github.mytv.music.playback.karaoke.KaraokeSources.onCurrentItem(mediaItem)
                    Karaoke.onCurrentMedia(mediaItem?.mediaId.orEmpty())
                }
            }
        })
        // 真正在解的音频格式：只认当前出声的那一路（交叉淡化的另一路等换主时再补上）
        created.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: DecoderReuseEvaluation?,
            ) {
                if (created === player) publishActualAudio(created, format)
            }
        })
        app?.rhythmAnalyzer?.let { analyzer ->
            created.addListener(object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    // 点歌、上一首 / 下一首、换了队列：渲染器的偏移不变，音频这边看着和同一首里跳转一样，得从这里告诉节拍跟踪。
                    // 自动接下一首由输出段偏移判断；单曲循环本来就该留着速度。
                    // 预载的那一路也在建队列，别拿它的换歌去清正在播的那一路的速度。
                    if (analyzer.isActiveSource(source) &&
                        (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK ||
                            reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
                    ) {
                        analyzer.onNewSong()
                    }
                }
            })
        }
        return created
    }

    /**
     * 自动接歌到了换页点：会话整体换到新播放器，音效、睡眠定时和律动分析跟着换过去。
     * 旧播放器这时可能还是在淡出的「尾巴」，由 [CrossfadeController] 淡完再释放；
     * 音频焦点也由它交接（先让尾巴放开、再让新播放器申请），这里不碰。
     */
    private fun promoteTo(next: ExoPlayer, slot: Int) {
        player?.removeListener(mediaButtonStateListener)
        player = next
        session?.setPlayer(next)
        com.github.mytv.music.playback.karaoke.KaraokeSources.onCurrentItem(next.currentMediaItem)
        Karaoke.onCurrentMedia(next.currentMediaItem?.mediaId.orEmpty())
        (application as? MyMusicApp)?.rhythmAnalyzer?.useSource(slot)
        equalizer?.let { controller -> attachEqualizer(next, controller) }
        (application as? MyMusicApp)?.sleepTimer?.attach(next)
        // 这一路的格式事件发生在它还不是会话播放器的时候，换主时补报一次
        publishActualAudio(next, next.audioFormat)
        // 预载那一路是按上一首的倍速起的，换主后按当前设置补写一次
        applyPlaybackSpeed(next, playbackSpeed)
        next.addListener(mediaButtonStateListener)
        refreshMediaButtonPreferences()
    }

    private val mediaButtonStateListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refreshMediaButtonPreferences()
        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = refreshMediaButtonPreferences()
    }

    private fun publishActualAudio(exo: ExoPlayer, format: Format?) {
        val mediaId = exo.currentMediaItem?.mediaId?.takeIf { it.isNotBlank() }
        val streamUrl = exo.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
        AudioFormatStatus.publish(
            if (mediaId == null || format == null) null else actualAudioFormat(mediaId, format, streamUrl),
        )
    }

    private fun attachEqualizer(player: ExoPlayer, controller: EqualizerController) {
        val sessionId = player.audioSessionId
        if (sessionId != C.AUDIO_SESSION_ID_UNSET) controller.attach(sessionId)
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (audioSessionId != C.AUDIO_SESSION_ID_UNSET) controller.attach(audioSessionId)
            }
        })
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    private fun startButtonStateUpdates(app: MyMusicApp?) {
        if (app == null) return
        player?.addListener(mediaButtonStateListener)
        buttonStateJob = app.appScope.launch {
            val model = app.musicViewModel
            combine(model.favorites, model.mediaCardFavoriteQueueChanges, FloatingLyricsService.overlayAttached, FloatingLyricsService.overlayLocked) { favorites, queue, attached, locked ->
                listOf(favorites.mapTo(HashSet()) { it.key }, queue, attached, locked)
            }.distinctUntilChanged().collect { refreshMediaButtonPreferences() }
        }
    }

    private fun lyricsShowing(): Boolean = mediaCardLyricsState(
        attached = FloatingLyricsService.overlayAttached.value,
        hasPermission = FloatingLyricsService.hasPermission(this),
        television = isTelevision(),
    )

    private fun mediaCardCommands(favorite: SessionCommand?): SessionCommands =
        MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().apply {
            if (!isTelevision()) add(mediaCardLyricsCommand)
            favorite?.let { add(it) }
        }.build()

    private fun buttonsFor(mediaId: String?, favoriteCommand: SessionCommand?): List<CommandButton> {
        val app = application as? MyMusicApp
        val favorite = app?.musicViewModel?.isMediaCardFavorite(mediaId) == true
        return mediaCardButtons(
            favoriteCommand, favorite, lyricsShowing(),
            floatingLyricsLocked = FloatingLyricsService.overlayLocked.value,
            includeLyrics = !isTelevision(),
        )
    }

    private fun refreshMediaButtonPreferences() {
        val currentSession = session ?: return
        val controller = currentSession.mediaNotificationControllerInfo ?: return
        val mediaId = currentSession.player.currentMediaItem?.mediaId
        val favoriteCommand = mediaCardFavoriteCommand(mediaId)
        // 平台会过滤未授权的按钮。先更新当前曲目的命令，再推送同一曲目的按钮。
        if (favoriteCommand != advertisedFavoriteCommand) {
            advertisedFavoriteCommand = favoriteCommand
            currentSession.setAvailableCommands(
                controller, mediaCardCommands(favoriteCommand), MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS,
            )
        }
        currentSession.setMediaButtonPreferences(controller, buttonsFor(mediaId, favoriteCommand))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Media3 会把这个 Intent 伪装成内部通知控制器，不能只在 onCustomCommand 校验。
        if (!notificationActions.accepts(intent)) return START_NOT_STICKY
        val result = super.onStartCommand(intent, flags, startId)
        (application as? MyMusicApp)?.let { app ->
            if (app.hasMusicViewModel) app.musicViewModel.syncPlaybackIsland()
        }
        // 蓝牙耳机、系统媒体控件在 App 没运行时按播放：媒体按键接收器用 startForegroundService 拉起服务，
        // 系统要求几秒内进前台。继续播放要先解析地址，断网时可能放不起来，到时还没进前台就自己收场，不让系统崩掉进程
        if (intent?.action == Intent.ACTION_MEDIA_BUTTON && Build.VERSION.SDK_INT >= 26 && !isPlaybackOngoing()) {
            handler.removeCallbacks(foregroundGuard)
            handler.postDelayed(foregroundGuard, FOREGROUND_GUARD_MS)
        }
        return result
    }

    private fun ensureForegroundOrStop() {
        if (isPlaybackOngoing()) return
        val manager = getSystemService(NotificationManager::class.java) ?: run {
            stopSelf()
            return
        }
        val notification = NotificationCompat.Builder(this, GUARD_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_mymusic)
            .setContentTitle(getString(R.string.playback_resume_failed))
            .setSilent(true)
            .build()
        runCatching {
            if (Build.VERSION.SDK_INT >= 26 && manager.getNotificationChannel(GUARD_CHANNEL) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(GUARD_CHANNEL, getString(R.string.playback_resume_channel), NotificationManager.IMPORTANCE_LOW)
                )
            }
            ServiceCompat.startForeground(
                this,
                GUARD_NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
            )
        }.onFailure {
            AppLog.w("PlaybackService", "续播失败提示不可用，停止服务：${it.message}")
        }
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    /**
     * 从最近任务划掉：在放就接着放；没在放就停掉服务。ViewModel 是进程级的、一直连着服务，
     * 先让它放开控制器，不然服务被绑着停不下来，通知栏会一直挂着一个暂停的播放器。
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val playing = session?.player?.isPlaying == true
        if (!isPlaybackOngoing() || !playing) {
            (application as? MyMusicApp)?.takeIf { it.hasMusicViewModel }?.musicViewModel?.releasePlayer()
            pauseAllPlayersAndStopSelf()
        }
    }

    override fun onDestroy() {
        if (running?.get() === this) running = null
        flymeLyrics?.detach()
        flymeLyrics = null
        buttonStateJob?.cancel()
        audioFocusJob?.cancel()
        audioOutputJob?.cancel()
        karaokeJob?.cancel()
        playbackSpeedJob?.cancel()
        sessionLyricsJob?.cancel()
        PlaybackIslandService.stop(this)
        AudioFormatStatus.publish(null)
        handler.removeCallbacks(foregroundGuard)
        crossfade?.release()
        crossfade = null
        (application as? MyMusicApp)?.sleepTimer?.detach()
        equalizer?.detach()
        equalizer = null
        (application as? MyMusicApp)?.rhythmAnalyzer?.setActive(false)
        session?.release()
        session = null
        player?.removeListener(mediaButtonStateListener)
        player?.release()
        player = null
        super.onDestroy()
    }

    /** 播放器是空的时候（进程刚起来）收到播放：从 ViewModel 取回上次的队列，当前这首解析好地址再交给 Media3 开播。 */
    private inner class ResumptionCallback : MediaSession.Callback {
        private fun accepted(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val mediaId = session.player.currentMediaItem?.mediaId
            val favoriteCommand = mediaCardFavoriteCommand(mediaId)
            advertisedFavoriteCommand = favoriteCommand
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(mediaCardCommands(favoriteCommand))
                .setMediaButtonPreferences(buttonsFor(mediaId, favoriteCommand))
                .build()
        }

        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            if (session.isMediaNotificationController(controller)) accepted(session, controller)
            else super.onConnect(session, controller)

        override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
            if (session.isMediaNotificationController(controller)) refreshMediaButtonPreferences()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (!session.isMediaNotificationController(controller)) {
                // 自定义命令只对系统媒体通知开放，避免其他控制器更改收藏或启动浮窗。
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_PERMISSION_DENIED))
            }
            val app = application as? MyMusicApp
                ?: return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            val isLyrics = customCommand == mediaCardLyricsCommand
            if (!isLyrics && !isMediaCardFavoriteAction(customCommand.customAction)) {
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            }
            val future = SettableFuture.create<SessionResult>()
            app.appScope.launch {
                val success = try {
                    if (isLyrics) {
                        // 等实际窗口挂载或移除，再接受下一次点击，切歌不会影响全局歌词开关。
                        app.musicViewModel.floatingLyricsCommandMutex.withLock {
                            applyMediaCardLyricsCommand(
                                sessionActive = this@PlaybackService.session === session,
                                television = app.isTelevision(),
                            ) {
                                if (FloatingLyricsService.overlayLocked.value) {
                                    app.settings.floatingLyricsLocked(false)
                                    true
                                } else {
                                    if (!FloatingLyricsService.hasPermission(app)) {
                                        android.widget.Toast.makeText(app, "请先在应用内允许悬浮窗权限", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                    app.musicViewModel.applyFloatingLyricsEnabled(!lyricsShowing())
                                }
                            }
                        }
                    } else {
                        app.musicViewModel.toggleFavoriteFromMediaSession(customCommand.customAction) {
                            if (this@PlaybackService.session === session) session.player.currentMediaItem?.mediaId else null
                        }
                    }
                } catch (e: CancellationException) {
                    future.cancel(false)
                    throw e
                } catch (e: Exception) {
                    AppLog.w("PlaybackService", "媒体卡片命令失败: ${e.message}")
                    false
                }
                refreshMediaButtonPreferences()
                future.set(SessionResult(if (success) SessionResult.RESULT_SUCCESS else SessionResult.RESULT_ERROR_INVALID_STATE))
            }
            return future
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val app = application as? MyMusicApp
                ?: return Futures.immediateFailedFuture(UnsupportedOperationException())
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            app.appScope.launch {
                val items = runCatching { app.musicViewModel.buildResumption(isForPlayback) }.getOrNull()
                if (items != null) future.set(items) else future.setException(IllegalStateException("没有可以继续播放的队列"))
            }
            return future
        }
    }

    companion object {
        private val MEDIA_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        private const val FOREGROUND_GUARD_MS = 8_000L
        private const val GUARD_CHANNEL = "playback_resume"
        private const val GUARD_NOTIFICATION_ID = 0x6d6d
        private const val OPEN_PLAYER_REQUEST = 0x6d65

        @Volatile
        private var running: java.lang.ref.WeakReference<PlaybackService>? = null

        /**
         * 强制退出：和「从最近任务划掉」一样用 [pauseAllPlayersAndStopSelf] 收场，在主线程调。
         * 只 stopService 不够——正在放时先暂停，Media3 暂停后还会把服务留在前台一阵子、自己再 start 一次，
         * 服务和通知就一直挂着。服务没起来返回 false。
         */
        internal fun stopNow(): Boolean {
            val service = running?.get() ?: return false
            service.pauseAllPlayersAndStopSelf()
            return true
        }
    }
}

/**
 * 系统媒体按键接收器（蓝牙耳机、Android 11+ 媒体控件的继续播放）。没有存下来的队列时没东西可放，
 * 就不拉起前台服务，免得服务起来了却进不了前台被系统判崩。
 */
@androidx.annotation.OptIn(UnstableApi::class)
class ResumeButtonReceiver : MediaButtonReceiver() {
    override fun shouldStartForegroundService(context: Context, intent: Intent): Boolean {
        val app = context.applicationContext as? MyMusicApp ?: return false
        return app.queueStore.hasSaved()
    }
}

/**
 * Apple 整曲开头 30s 左右是另一把 key（默认 key），Media3 每份 HLS 清单只按一把 key 建
 * DRM 会话——两把混在一份清单里时整轨只用其中一把，另一段解成静音（实测）。Provider 因此
 * 把它单独写成一份清单，这里把两段拼成一个媒体项：播放位置、歌词、进度条仍然是一首歌。
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class AppleIntroMediaSourceFactory(
    private val base: MediaSource.Factory,
) : MediaSource.Factory {

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val main = base.createMediaSource(mediaItem)
        // 队列里还没解析的整曲（最近播放存的是清空过的地址）主源是空地址的 Progressive 源：
        // ConcatenatingMediaSource2 不接受没有占位时长的 Progressive 源，抛异常会让
        // ExoPlayer.setMediaItems 整份队列都装不进去（点了没反应，播放器 0 首）。
        // 等这首轮到、地址解析成 HLS 后播放侧会重建媒体项，那时再拼开头段。
        val mainUri = mediaItem.localConfiguration?.uri?.toString().orEmpty()
        if (!mainUri.contains(".m3u8", ignoreCase = true)) return main
        val introUrl = mediaItem.mediaMetadata.extras
            ?.getString(AppleWidevineDrmCallback.EXTRA_DRM_INTRO_URL)
            ?.takeIf { it.isNotBlank() } ?: return main
        val drm = mediaItem.localConfiguration?.drmConfiguration ?: return main
        val adamId = AppleWidevineDrmCallback.parseQuery(drm.licenseUri?.toString().orEmpty())["adamId"].orEmpty()
        if (adamId.isBlank()) return main
        val introItem = mediaItem.buildUpon()
            .setUri(introUrl)
            // 去掉 extras，免得再拼一层
            .setMediaMetadata(MediaMetadata.Builder().build())
            .setDrmConfiguration(
                drm.buildUpon()
                    .setLicenseUri(
                        AppleWidevineDrmCallback.licenseUri(
                            adamId,
                            com.github.mytv.music.data.native.AppleHlsManifest.defaultWidevineKeyUri(),
                        ),
                    )
                    .build(),
            )
            .build()
        return ConcatenatingMediaSource2.Builder()
            .add(base.createMediaSource(introItem))
            .add(main)
            .setMediaItem(mediaItem)
            .build()
    }

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory = this

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory = this

    override fun getSupportedTypes(): IntArray = base.supportedTypes
}

@androidx.annotation.OptIn(UnstableApi::class)
private class RhythmRenderersFactory(
    context: Context,
    private val analyzer: RhythmAnalyzer,
    private val source: Int,
    private val crossfadeParams: CrossfadeParams,
    private val modeProvider: () -> AudioOutputMode,
) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParams: Boolean,
    ): AudioSink {
        // 伴唱减人声放最前：后面的律动分析、音量和交叉淡化都看减完的声音
        val vocal = VocalMixAudioProcessor(source)
        // 底层 sink 的能力里带上基础直通编码（见 passthroughCapabilities）；是否真的直通由
        // RhythmAudioSink 在格式协商时按设置和设备实时能力决定。
        // 带 Context 的 Builder 会忽略 setAudioCapabilities、自己监听 HDMI，只能用不带 Context 的版本。
        @Suppress("DEPRECATION")
        val sink = DefaultAudioSink.Builder()
            .setAudioCapabilities(passthroughCapabilities(context))
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
            .setAudioProcessors(
                arrayOf(
                    vocal,
                    TeeAudioProcessor(analyzer.sink(source)),
                    VolumeGainAudioProcessor(),
                    CrossfadeAudioProcessor(crossfadeParams),
                )
            )
            .build()
        return RhythmAudioSink(sink, analyzer, source, vocal, context, modeProvider)
    }

    /**
     * 底层 sink 的音频能力：设备上报的 PCM 编码照旧保留；AC-3 / E-AC-3 / DTS 这三样基础压缩
     * 编码强制带上（电视漏报、或数字音频输出没打开时也能试直通）。JOC、DTS-HD、TrueHD 这些
     * 高阶编码只在设备自己上报时加入——强行声明一个只支持 E-AC-3 的设备能放 JOC，AudioTrack
     * 初始化会直接失败，反而比退回基础层更糟。
     */
    @Suppress("DEPRECATION")
    private fun passthroughCapabilities(context: Context): AudioCapabilities {
        val device = runCatching { AudioCapabilities.getCapabilities(context) }
            .getOrDefault(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
        val encodings = buildList {
            add(C.ENCODING_PCM_16BIT)
            if (device.supportsEncoding(C.ENCODING_PCM_FLOAT)) add(C.ENCODING_PCM_FLOAT)
            if (device.supportsEncoding(C.ENCODING_PCM_24BIT)) add(C.ENCODING_PCM_24BIT)
            if (device.supportsEncoding(C.ENCODING_PCM_32BIT)) add(C.ENCODING_PCM_32BIT)
            add(C.ENCODING_AC3)
            add(C.ENCODING_E_AC3)
            add(C.ENCODING_DTS)
            if (device.supportsEncoding(C.ENCODING_DTS_HD)) add(C.ENCODING_DTS_HD)
            if (device.supportsEncoding(C.ENCODING_DOLBY_TRUEHD)) add(C.ENCODING_DOLBY_TRUEHD)
            if (device.supportsEncoding(C.ENCODING_E_AC3_JOC)) add(C.ENCODING_E_AC3_JOC)
            if (device.supportsEncoding(C.ENCODING_AC4)) add(C.ENCODING_AC4)
            if (device.supportsEncoding(C.ENCODING_DTS_UHD_P2)) add(C.ENCODING_DTS_UHD_P2)
        }
        return AudioCapabilities(encodings.toIntArray(), 10)
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        super.buildAudioRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            out,
        )
        // PREFER 会把 FFmpeg 排在平台解码器前面；它只该在平台解不了时兜底。
        // FLAC 扩展保持在最前（24 位无损绕开厂商解码器），FFmpeg 挪到最后。
        val ffmpeg = out.indexOfFirst { it is FfmpegAudioRenderer }
        if (ffmpeg >= 0) out.add(out.removeAt(ffmpeg))
    }
}
