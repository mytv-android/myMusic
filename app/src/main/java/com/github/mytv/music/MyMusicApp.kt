package com.github.mytv.music

import kotlinx.coroutines.flow.first
import android.app.Application
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.work.Configuration
import com.github.mytv.music.data.AppDatabase
import com.github.mytv.music.data.AccountProfileStore
import com.github.mytv.music.data.ListenTaskStore
import com.github.mytv.music.data.MusicRepository
import com.github.mytv.music.data.SettingsStore
import com.github.mytv.music.data.ai.AiSettings
import com.github.mytv.music.data.ai.resolveClassificationSettings
import com.github.mytv.music.harness.HarnessStore
import com.github.mytv.music.data.lx.LxSources
import com.github.mytv.music.data.native.AppleTokenCache
import com.github.mytv.music.data.native.KugouProvider
import com.github.mytv.music.data.native.MHubProvider
import com.github.mytv.music.data.native.MHubTls
import com.github.mytv.music.data.native.NativeProviders
import com.github.mytv.music.data.native.SodaPlayReporter
import com.github.mytv.music.data.native.SodaProvider
import com.github.mytv.music.data.subsonic.SubsonicManager
import com.github.mytv.music.data.subsonic.SubsonicRoutingDataSourceFactory
import com.github.mytv.music.data.playreport.KuwoPlayReporter
import com.github.mytv.music.data.playreport.NetEasePlayReporter
import com.github.mytv.music.data.playreport.PlayReportHub
import com.github.mytv.music.data.playreport.QQPlayReporter
import com.github.mytv.music.data.playreport.QianqianPlayReporter
import com.github.mytv.music.data.sync.SecretStore
import com.github.mytv.music.data.sync.SyncCoordinator
import com.github.mytv.music.data.update.UpdateRepository
import com.github.mytv.music.playback.AdjustableLruEvictor
import com.github.mytv.music.playback.AppleSession
import com.github.mytv.music.playback.BilibiliCdnFactory
import com.github.mytv.music.playback.playbackDefaultDataSourceFactory
import com.github.mytv.music.playback.EqualizerController
import com.github.mytv.music.playback.FlymeStatusBarLyrics
import com.github.mytv.music.playback.QueueStore
import com.github.mytv.music.playback.RhythmAnalyzer
import com.github.mytv.music.playback.ScreensaverState
import com.github.mytv.music.playback.SleepTimer
import com.github.mytv.music.ui.MusicViewModel
import com.github.mytv.music.widget.ChartWidgetWorker
import com.github.mytv.music.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.github.mytv.music.ui.theme.isTelevision
import java.io.File

@androidx.annotation.OptIn(UnstableApi::class)
class MyMusicApp : Application(), ViewModelStoreOwner, Configuration.Provider {
    lateinit var repository: MusicRepository
    lateinit var settings: SettingsStore
    lateinit var subsonic: SubsonicManager
    lateinit var database: AppDatabase
    lateinit var mediaCache: SimpleCache
    lateinit var cacheEvictor: AdjustableLruEvictor
    lateinit var secretStore: SecretStore
    lateinit var equalizer: EqualizerController
    lateinit var rhythmAnalyzer: RhythmAnalyzer
    /** 切歌过渡的离线分析缓存；播放侧在主线程上同步读 [AutomixAnalysisStore.cached]。 */
    lateinit var automixStore: com.github.mytv.music.playback.AutomixAnalysisStore
    /**
     * 取音频字节用的数据源，播放和下载共用：跨协议重定向、B 站防盗链、MHub 免证书、
     * WebDAV/Subsonic 认证。下载少了任何一层，同一个 CDN 地址就会 403。
     */
    val streamDataSourceFactory: DataSource.Factory by lazy {
        BilibiliCdnFactory(
            fallback = MHubTls.RoutingFactory(
                fallback = SubsonicRoutingDataSourceFactory(
                    clients = { subsonic.routingClients() },
                    fallback = cloud.routing(playbackDefaultDataSourceFactory(this)),
                ),
            )
        )
    }
    val automixAnalyzer by lazy {
        // 和播放侧同一套工厂：本地歌的 WebDAV 副本带认证，B 站/MHub 也能直接读。
        // 播放缓存关掉时不给缓存，在线歌曲直接从上游读完就删临时文件。
        com.github.mytv.music.playback.AutomixAnalyzer(
            this,
            { if (com.github.mytv.music.playback.PlaybackCachePolicy.enabled) mediaCache else null },
            automixStore,
        ) { streamDataSourceFactory }
    }
    lateinit var sync: SyncCoordinator
    lateinit var update: UpdateRepository
    lateinit var queueStore: QueueStore
    /** 「天天听歌」福利中心：听歌时长、任务领取和 VIP 天数，只存本机。 */
    lateinit var listenTasks: ListenTaskStore
    /** 平台账号资料（头像、昵称、会员等级）的本机缓存，见 AccountProfileStore。 */
    lateinit var accountProfiles: AccountProfileStore

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val sleepTimer by lazy { SleepTimer(appScope) }
    internal val flymeStatusBarLyrics by lazy { FlymeStatusBarLyrics(this) }
    /** 网易云盘、QQ 云盘、WebDAV 三种云端（本地歌的云端副本）；WebDAV 用同步里配好的账号。 */
    val cloud by lazy { com.github.mytv.music.data.cloud.CloudHub(settings, sync.webDavAccounts, appScope) }

    /** 本地音乐库：扫描、匹配、本地歌的播放解析和歌词，以及跨设备的线索（云端副本、匹配、所在设备）。 */
    val localLibrary by lazy {
        com.github.mytv.music.data.local.LocalLibrary(
            this,
            database.localTracks(),
            database.localRefs(),
            settings,
            repository,
            cloud,
            appScope,
        )
    }

    /**
     * 本地歌上传：网易云盘、WebDAV 各一条串行队列，落盘在 cloud_uploads，后台用 WorkManager 前台服务跑。
     * 启动时在 onCreate 里放回队列；后台任务被系统拉起时也会第一次取到它。
     */
    val localUploads by lazy {
        com.github.mytv.music.data.local.LocalUploads(localLibrary, cloud, database.localUploads(), sync.webDavAccounts)
    }

    override val viewModelStore = ViewModelStore()

    /**
     * 整个进程共用的播放 ViewModel：界面、桌面小组件、播放服务（继续播放）都用它，界面关掉后组件仍能控制播放器、
     * 解析下一首。MediaController 绑在创建它的线程的 Looper 上，所以只能在主线程第一次取。
     */
    private val musicViewModelLazy = lazy {
        check(Looper.myLooper() == Looper.getMainLooper()) { "musicViewModel 只能在主线程创建" }
        ViewModelProvider(this, ViewModelProvider.AndroidViewModelFactory.getInstance(this))[MusicViewModel::class.java]
    }
    val musicViewModel: MusicViewModel by musicViewModelLazy
    /** 模型设置独立于聊天内核运行，启动迁移和分类共用同一实例。 */
    val harnessStore: HarnessStore by lazy { HarnessStore(this, secretStore) }

    suspend fun classificationSettings(): AiSettings =
        harnessStore.resolveClassificationSettings(settings.readAiSettings())

    /** 应用内 myHarness：运行内核随界面首次使用创建，模型配置、会话与权限都只存本机。 */
    val harness by lazy {
        com.github.mytv.music.harness.HarnessRuntime(
            this,
            musicViewModel,
            com.github.mytv.music.ui.MusicActions(musicViewModel),
        )
    }

    /** 可选局域网 MCP 服务端：默认关闭，仅在用户显式开启时监听局域网端口。 */
    val mcpServer by lazy {
        com.github.mytv.music.harness.mcp.McpServerController(this, appScope)
    }

    /** ViewModel 已经建过了；播放服务收尾时只在它存在时通知，不为此新建一个。 */
    val hasMusicViewModel: Boolean get() = musicViewModelLazy.isInitialized()

    /**
     * WorkManager 改由这里按需初始化（清单里已去掉 androidx.startup 的自动初始化）：
     * 第一次取 WorkManager.getInstance 时才建， Glance 刷新组件、同步 Worker 都在解锁后。
     * 进程处于 DE 上下文或用户尚未解锁时不要取，见 [BackgroundWork]。
     */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    /**
     * K 歌：本机偏好和伴奏来源调度。找伴奏版的搜索和应用内搜索页同一个聚合搜索、同一份启用平台；
     * 「我的歌单」查自建、导入 / 绑定的平台歌单、我的收藏和本地音乐。
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun initKaraoke() {
        com.github.mytv.music.playback.karaoke.KaraokePrefs.init(this)
        com.github.mytv.music.playback.karaoke.KaraokeSources.init(
            context = this,
            currentSong = { if (musicViewModelLazy.isInitialized()) musicViewModel.state.value.current else null },
            searchNet = { query ->
                if (musicViewModelLazy.isInitialized()) {
                    musicViewModel.searchForAccompaniment(query)
                } else {
                    kotlinx.coroutines.flow.flowOf(emptyList())
                }
            },
            searchMine = { query ->
                if (musicViewModelLazy.isInitialized()) musicViewModel.searchMineForAccompaniment(query) else emptyList()
            },
            search = { provider, query ->
                val cookies = settings.state.first().cookies
                repository.searchSongs(provider, cookies[provider].orEmpty(), query)
            },
            resolver = { candidate ->
                val cookies = settings.state.first().cookies
                repository.downloadUrl(candidate, cookies[candidate.source].orEmpty()).takeIf { it.isNotBlank() }
            },
            cookies = { if (musicViewModelLazy.isInitialized()) musicViewModel.state.value.cookies else emptyMap() },
            upcoming = {
                if (musicViewModelLazy.isInitialized()) {
                    val state = musicViewModel.state.value
                    val index = state.queue.indexOfFirst { it.key == state.current?.key }
                    if (index >= 0) state.queue.drop(index + 1) else emptyList()
                } else {
                    emptyList()
                }
            },
            twins = { song ->
                if (musicViewModelLazy.isInitialized()) {
                    val state = musicViewModel.state.value
                    (listOfNotNull(state.currentTrack) + state.canonicalQueue)
                        .firstOrNull { track -> track.sources.any { it.song.key == song.key } }
                        ?.sources?.map { it.song }
                        .orEmpty()
                } else {
                    emptyList()
                }
            },
        )
    }

    override fun onCreate() {
        super.onCreate()
        // 先于仓库、数据库和后台组件安装；写报告失败也会交还 Android 原 handler。
        CrashReporter.install(this)
        LxSources.attach(this)
        // 解析层多认识的平台（汽水等）不会写进已导入脚本的能力表，启动时后台补探一次；
        // 只对旧版本的记录跑 QuickJS，不挡启动，失败保留旧表等下次
        appScope.launch(Dispatchers.IO) {
            runCatching { LxSources.refreshStaleCapabilities() }
                .onFailure { android.util.Log.w("MyMusicApp", "音源能力表重探失败：${it.message}") }
        }
        AppleTokenCache.attach(this)
        // 电视没有可靠的 System WebView：QQ 扫码直接用原生取码，不再先等隐藏 WebView 超时
        com.github.mytv.music.data.native.configureQQPreferNativeQr(isTelevision())
        val backgroundWork = BackgroundWork.available(this)
        if (!backgroundWork) {
            android.util.Log.w("MyMusicApp", "设备保护存储或未解锁上下文：跳过桌面组件与 WorkManager 后台调度")
        }
        registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: android.app.Activity) = ForegroundActivity.set(activity)
            override fun onActivityPaused(activity: android.app.Activity) = ForegroundActivity.clear(activity)
            override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: android.os.Bundle?) {}
            override fun onActivityStarted(activity: android.app.Activity) {}
            override fun onActivityStopped(activity: android.app.Activity) {}
            override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: android.os.Bundle) {}
            override fun onActivityDestroyed(activity: android.app.Activity) {}
        })
        repository = MusicRepository()
        secretStore = SecretStore(this)
        settings = SettingsStore(this, harnessStore)
        appScope.launch(Dispatchers.IO) {
            // 所有设置读取也会通过同一事务迁移，失败保留原配置供下一次重试。
            runCatching { settings.readAiSettings() }
        }
        initKaraoke()
        SodaProvider.configureCookieWriter { expectedCookie, updates ->
            settings.rotateCookieIfCurrent(SodaProvider.SODA_PROVIDER_ID, expectedCookie, updates)
        }
        database = AppDatabase.create(this)
        subsonic = SubsonicManager(this, settings, appScope, database)
        cacheEvictor = AdjustableLruEvictor(defaultCacheLimitMb() * MB) { cacheDir.usableSpace }
        mediaCache = createMediaCache()
        // 旧版本留下的汽水边下边解文件不会自己过期，启动时按上限清一次
        appScope.launch(Dispatchers.IO) {
            SodaProvider.trimSodaCache(File(cacheDir, SodaProvider.SODA_CACHE_DIR))
        }
        appScope.launch(Dispatchers.IO) {
            settings.state.map { it.cookies }.distinctUntilChanged().collect { cookies ->
                subsonic.syncAccounts(cookies)
            }
        }
        appScope.launch(Dispatchers.IO) {
            settings.state.map { it.cacheLimitMb }.distinctUntilChanged().collect { mb ->
                // 0 是设置里的「关闭」：不再走播放缓存，顺便把已缓存的清掉；-1 是没设置过，用设备默认
                com.github.mytv.music.playback.PlaybackCachePolicy.update(enabled = mb != 0)
                val limit = if (mb < 0) defaultCacheLimitMb() else mb
                cacheEvictor.updateMaxBytes(limit * MB)
            }
        }
        appScope.launch(Dispatchers.IO) {
            settings.state.map { it.playerVolume }.distinctUntilChanged().collect { percent ->
                // 播放器音量：应用内独立于系统音量的那一份，音频处理链每帧读它（见 PlayerVolumeState）
                com.github.mytv.music.playback.PlayerVolumeState.update(percent)
            }
        }
        appScope.launch(Dispatchers.IO) {
            settings.state
                .map { Triple(it.sodaSignerUrl, it.sodaSignerToken, it.sodaSignerEnabled) }
                .distinctUntilChanged()
                .collect { (url, token, enabled) -> SodaProvider.configureSigner(url, token, enabled) }
        }
        equalizer = EqualizerController(this, settings)
        rhythmAnalyzer = RhythmAnalyzer()
        automixStore = com.github.mytv.music.playback.AutomixAnalysisStore(database.dao())
        sync = SyncCoordinator(
            context = this,
            db = database,
            libraryDao = database.library(),
            syncDao = database.sync(),
            secretStore = secretStore,
            settings = settings,
            scope = appScope,
        )
        update = UpdateRepository(this, settings)
        subsonic.onLocalChange = sync::onLocalChange
        // 本地歌的线索跟着歌单同步：建快照时从本地音乐库取，合并完写回；线索一变（换匹配、上传、删云端）就防抖同步
        sync.localRefs = localLibrary.syncRefs
        localLibrary.onRefsChanged = { sync.onLocalChange() }
        // 洛雪自定义音源跟着同步走：脚本正文进同步文件，换设备直接能播
        sync.lxStore = LxSources.syncStore()
        // 本地音乐：启动后等一会儿做一遍增量扫描（没给权限、没加文件夹时什么都不做）
        localLibrary.startupScan()
        // 上传队列：放回上次没传完的；没有后台任务可用（解锁前的进程）时 runner 为空，在进程里直接传
        if (backgroundWork) {
            localUploads.runner = com.github.mytv.music.data.local.LocalUploadWorker.runner(this, appScope)
        }
        localUploads.start()
        // 日志导出用的设备和版本信息，启动时采一次就够
        AppLog.captureHeader(this)
        queueStore = QueueStore(this)
        listenTasks = ListenTaskStore(this)
        accountProfiles = AccountProfileStore(this)
        // 播放上报：开关、落盘的设备指纹、平台 Cookie 都从设置里来，
        // 和签名器一样改设置即时生效，不需要重启
        var reportDeviceIdReady = false
        var sodaDiagLogged = false
        // 汽水扫码登录的护照设备身份：落盘后所有二维码复用同一个（服务端按它补发 odin_tt）
        var sodaLoginDeviceReady = false
        // 酷狗扫码登录的设备身份：mid 参与客户端签名，落盘后所有登录复用同一个
        var kugouLoginDeviceReady = false
        // 网易云播放上报的设备号：和 MUSIC_U 拼在同一个 Cookie 头里，服务端按它归并听歌排行
        var neteaseWeblogDeviceReady = false
        // MHub 登录时上报的设备号：只在登录 body 里出现一次，落盘让每次登录都是同一台设备
        var mhubLoginDeviceReady = false
        appScope.launch(Dispatchers.IO) {
            settings.state.collect { values ->
                PlayReportHub.setEnabled(values.playReportEnabled)
                PlayReportHub.updateCookies(values.cookies)
                AppleSession.update(values.cookies)
                SodaProvider.configureFallbackDeviceId(values.sodaReportDeviceId)
                // 登录设备身份：落盘的那一份，所有二维码复用（服务端按它补发 odin_tt）。
                // 启动时过一遍 sodaLoginDevice()：它负责生成，也给上一版生成却没记时间戳的
                // 身份补一个——同步要按时间戳判新旧，没记过的身份在同步里永远算最旧
                if (!sodaLoginDeviceReady) {
                    sodaLoginDeviceReady = true
                    val (deviceId, installId) = settings.sodaLoginDevice()
                    SodaProvider.configureLoginDevice(deviceId, installId)
                } else {
                    SodaProvider.configureLoginDevice(values.sodaLoginDeviceId, values.sodaLoginInstallId)
                }
                // 酷狗登录设备：同样落盘复用。kugouLoginDevice() 优先认 Cookie 里那份 GUID，
                // 所以另一台设备登录后 Cookie 同步过来，下一次登录还是同一台设备
                if (!kugouLoginDeviceReady) {
                    kugouLoginDeviceReady = true
                    KugouProvider.configureLoginDevice(settings.kugouLoginDevice())
                } else {
                    // 会话进行中同步带来的酷狗 Cookie：它的 GUID 才是该沿用的种子，重新认一次，
                    // 不然要等下次冷启动才换得过来。认不到就保持现状——空种子会把身份打回随机
                    val synced = kugouCookieGuid(values.cookies)
                    if (synced != null) KugouProvider.configureLoginDevice(synced)
                }
                // 网易云上报设备号：落盘复用，并随同步走（MUSIC_U 是同步的，它不能各进程一份）
                if (!neteaseWeblogDeviceReady) {
                    neteaseWeblogDeviceReady = true
                    NetEasePlayReporter.configureDeviceId(settings.neteaseWeblogDevice())
                } else if (values.neteaseWeblogDevice.isNotBlank()) {
                    NetEasePlayReporter.configureDeviceId(values.neteaseWeblogDevice)
                }
                // MHub 登录设备号：落盘复用，但**不进同步**——同步会让所有安装共用一个
                // device_id，服务端反而更分不清是哪台设备
                if (!mhubLoginDeviceReady) {
                    mhubLoginDeviceReady = true
                    MHubProvider.configureLoginDevice(settings.mhubLoginDevice())
                } else if (values.mhubLoginDevice.isNotBlank()) {
                    MHubProvider.configureLoginDevice(values.mhubLoginDevice)
                }
                // 业务设备指纹不是播放上报的附属品：即使关了上报，取流/风控也必须跨启动稳定。
                // 第一次收集设置时无条件生成并落盘，之后同步或用户修改再跟随。
                if (!reportDeviceIdReady) {
                    reportDeviceIdReady = true
                    SodaProvider.configureFallbackDeviceId(settings.sodaReportDeviceId())
                } else {
                    SodaProvider.configureFallbackDeviceId(values.sodaReportDeviceId)
                }
                // 汽水「只能试听」类反馈先看这里：登录态字段和签名器配置各是什么
                if (!sodaDiagLogged) {
                    sodaDiagLogged = true
                    val sodaCookie = values.cookies[SodaProvider.SODA_PROVIDER_ID].orEmpty()
                    AppLog.i(
                        SodaProvider.TAG,
                        "启动状态 汽水cookie=${SodaProvider.cookieFieldNames(sodaCookie)} 签名器=" + when {
                            !values.sodaSignerEnabled -> "关闭"
                            values.sodaSignerUrl.isBlank() -> "SodaM公共"
                            else -> "自定义(${values.sodaSignerUrl})"
                        } + " token=${if (values.sodaSignerToken.isBlank()) "内置" else "自填"}",
                    )
                }
            }
        }
        val sodaProvider = NativeProviders.get(SodaProvider.SODA_PROVIDER_ID) as? SodaProvider
        if (sodaProvider != null) {
            PlayReportHub.register(
                SodaPlayReporter(
                    provider = sodaProvider,
                    cookie = { PlayReportHub.cookie(SodaProvider.SODA_PROVIDER_ID) },
                    deviceId = { sodaProvider.effectiveDeviceId() },
                ),
            )
        }
        // 其余平台：有公开上报接口的才注册，咪咕 / JOOX 没有，见 README
        PlayReportHub.register(
            NetEasePlayReporter(
                cookie = { PlayReportHub.cookie("netease") },
                deviceId = { NetEasePlayReporter.effectiveDeviceId() },
            ),
        )
        PlayReportHub.register(QQPlayReporter { PlayReportHub.cookie("qq") })
        PlayReportHub.register(KuwoPlayReporter { PlayReportHub.cookie("kuwo") })
        PlayReportHub.register(QianqianPlayReporter { PlayReportHub.cookie("qianqian") })
        // 屏保、息屏的状态：电视上这时候「离开应用」不是用户真的走了，音乐不能停
        ScreensaverState.start(this)
        // 桌面小组件：播放、设置、收藏、亮灭屏变化时合并刷新，电视上同样启用。
        // DE 上下文里 Glance 依赖的 WorkManager 起不来，直接不启动组件这条链路，主界面照常可用。
        if (backgroundWork) WidgetUpdater.start(this)
        // 可选局域网 MCP 服务端：默认关闭，开启后在应用启动时自动恢复监听
        if (backgroundWork) mcpServer.startObserving()
    }

    /**
     * MY_PACKAGE_REPLACED：Application.onCreate 已重建仓库、上传队列和组件监听，
     * 这里只补进程内组件不会自动恢复的定时调度与前台同步。现有实现没有跨进程闹钟。
     */
    fun restoreAfterPackageReplaced() {
        if (!BackgroundWork.available(this)) return
        localLibrary.startupScan()
        sync.syncIfStaleOnForeground()
        WidgetUpdater.start(this)
        ChartWidgetWorker.schedule(this)
    }

    private fun createMediaCache(): SimpleCache {
        val directory = File(cacheDir, "media")
        return runCatching {
            SimpleCache(directory, cacheEvictor)
        }.getOrElse {
            directory.deleteRecursively()
            SimpleCache(directory, cacheEvictor)
        }
    }

    /** 电视盒子存储小，默认 256 MB；其他设备 512 MB。 */
    fun defaultCacheLimitMb(): Int = if (isTelevision()) 256 else 512

    /**
     * 从同步过来的酷狗 Cookie 里取出那份 GUID：另一台设备登录后 Cookie 整份同步过来，
     * 下一次登录就该沿用它的设备身份，不然服务端看到「同一个账号换回一台陌生设备」。
     */
    private fun kugouCookieGuid(cookies: Map<String, String>): String? {
        val raw = cookies[KugouProvider.KUGOU_PROVIDER_ID] ?: return null
        for (pair in raw.split(';')) {
            val trimmed = pair.trim()
            if (trimmed.isEmpty()) continue
            val index = trimmed.indexOf('=')
            if (index <= 0) continue
            if (trimmed.substring(0, index).trim() == "KUGOU_API_GUID") {
                return trimmed.substring(index + 1).trim().takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    companion object {
        private const val MB = 1024L * 1024
    }
}
