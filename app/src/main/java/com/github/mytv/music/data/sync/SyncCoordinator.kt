package com.github.mytv.music.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.room.withTransaction
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import com.github.mytv.music.BackgroundWork
import com.github.mytv.music.data.AppDatabase
import com.github.mytv.music.data.LibraryDao
import com.github.mytv.music.data.PlaylistEntity
import com.github.mytv.music.data.PlaylistEntryEntity
import com.github.mytv.music.data.SavedSong
import com.github.mytv.music.data.SavedSongTombstone
import com.github.mytv.music.data.SettingsStore
import com.github.mytv.music.data.NeteaseIdentitySnapshot
import com.github.mytv.music.data.SodaIdentitySnapshot
import com.github.mytv.music.data.SyncAccountEntity
import com.github.mytv.music.data.SyncBaseEntity
import com.github.mytv.music.data.SyncConflictEntity
import com.github.mytv.music.data.SyncDao
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.webdav.WebDavAccount
import com.github.mytv.music.data.webdav.WebDavAccountInfo
import com.github.mytv.music.data.webdav.WebDavAccountStore
import com.github.mytv.music.data.webdav.WebDavCertificate
import com.github.mytv.music.data.webdav.WebDavErrorKind
import com.github.mytv.music.data.webdav.WebDavException
import com.github.mytv.music.data.webdav.WebDavMessages
import com.github.mytv.music.data.webdav.WebDavTrust
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class SyncStatus { NoAccount, Idle, Syncing, NeedsAttention, Error }

data class SyncConflictUi(
    val playlistId: String,
    val name: String,
    val localTracks: Int,
    val remoteTracks: Int,
    val localUpdatedAt: Long,
    val remoteUpdatedAt: Long,
    val localDeleted: Boolean,
    val remoteDeleted: Boolean,
)

data class InitialMergePreview(
    val provider: String,
    val providerLabel: String,
    val localPlaylists: Int,
    val localTracks: Int,
    val remotePlaylists: Int,
    val remoteTracks: Int,
    val localFavorites: Int = 0,
    val remoteFavorites: Int = 0,
    val localCookies: Int = 0,
    val remoteCookies: Int = 0,
)

data class SyncUiState(
    val account: SyncAccountEntity? = null,
    val providerLabel: String = "",
    val status: SyncStatus = SyncStatus.NoAccount,
    val phase: String = "",
    val message: String = "",
    val error: String = "",
    val conflicts: List<SyncConflictUi> = emptyList(),
    val playlistCount: Int = 0,
    val trackCount: Int = 0,
    val favoritesCount: Int = 0,
    val cookieCount: Int = 0,
    val initialMerge: InitialMergePreview? = null,
    /** 本机保存的 WebDAV 账号（不含密码）；同步位置和以后的上传共用。 */
    val webDav: WebDavAccountInfo? = null,
    val webDavCheck: WebDavCheckUi = WebDavCheckUi(),
    /** 上次上传的同步文件超过 1 MB 时的提示（不拦同步，见 [SyncSizeBudget]）；没超为空。 */
    val sizeNotice: String = "",
)

/**
 * “测试连接”的结果。[target] 是被测账号的 [WebDavAccount.locationKey]：表单改了地址或用户名后，
 * 旧结果对不上就不显示，免得把上一个服务器的“能读写”当成这一个的。
 */
data class WebDavCheckUi(
    val running: Boolean = false,
    val ok: Boolean = false,
    val message: String = "",
    val target: String = "",
    /** 测的是本机保存的账号（已连接卡片上的按钮），不是表单里还没保存的草稿。 */
    val saved: Boolean = false,
    /**
     * 打开“信任自签名证书”时这次读到的服务器证书。用户看过它再点连接，连接就钉这一张
     * （表单把它放进 [WebDavAccount.pinnedCertificate] 传回来）。
     */
    val certificate: WebDavCertificate? = null,
    /** 读到的证书和本机记下的不一样：测试停在发密码之前，等用户点“信任新证书”。 */
    val certificateChanged: Boolean = false,
)

data class SyncEvent(val message: String, val error: Boolean = false)

private data class PendingInitial(
    val providerId: String,
    val accountLabel: String,
    val remoteId: String,
    val remoteFile: RemoteFile,
    val token: String,
    val local: SyncSnapshot,
    val remote: SyncSnapshot,
)

class SyncCoordinator(
    private val context: Context,
    private val db: AppDatabase,
    private val libraryDao: LibraryDao,
    private val syncDao: SyncDao,
    private val secretStore: SecretStore,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    /** WebDAV 账号是独立实体：同步位置用它，以后的“上传到 WebDAV”也用它。 */
    val webDavAccounts: WebDavAccountStore = WebDavAccountStore(context, secretStore),
) {
    /**
     * 本地音乐的线索（云端位置、匹配、文件所在设备）：建快照时从它取，合并完写回它。
     * MyMusicApp 建好本地音乐库后接上；没接时本地歌照 v2 的样子只同步歌名歌手。
     */
    @Volatile var localRefs: LocalSyncRefs? = null

    /** 洛雪自定义音源：没接时同步文件里不写这一块（单元测试和老版本行为不变）。 */
    @Volatile var lxStore: LxSyncStore? = null

    /**
     * 绑定歌单只同步绑定、不同步镜像曲目：应用完云端快照后如果发现某个绑定歌单需要
     * 从平台补内容，就调这个（由 MusicViewModel 接上刷新）。应用不在前台时没人接，
     * 下次进“我的”会按 [refreshStaleBoundPlaylists] 的过期检查补上。
     */
    @Volatile var onBoundPlaylistsStale: (() -> Unit)? = null

    private val _state = MutableStateFlow(SyncUiState())
    val state: StateFlow<SyncUiState> = _state.asStateFlow()
    private val _events = MutableSharedFlow<SyncEvent>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    private val webDavProvider = WebDavSyncProvider()
    private val providers: Map<String, PlaylistSyncProvider> = mapOf(
        "gist" to GistSyncProvider(),
        "gitee" to GiteeSyncProvider(),
        WebDavSyncProvider.ID to webDavProvider,
    )
    fun availableProviders(): List<Pair<String, String>> =
        providers.values.map { it.id to it.label }

    private val mutex = Mutex()
    private var pendingInitial: PendingInitial? = null

    /**
     * WebDAV 回过 401 的那个位置。自动同步（改歌单、回前台、WorkManager 重试）不再拿错密码去撞，
     * Nextcloud 之类会因为连续失败把 IP 限速甚至锁号；手动同步或重新连接时才清掉。
     */
    @Volatile private var authBlocked: String? = null
    private var localChangeJob: Job? = null
    private val musicDao = db.dao()

    private val deviceId: String by lazy {
        val preferences = context.getSharedPreferences("mymusic_device", Context.MODE_PRIVATE)
        preferences.getString("device_id", null)?.takeIf { it.isNotBlank() } ?: run {
            val created = UUID.randomUUID().toString().replace("-", "").take(8)
            preferences.edit().putString("device_id", created).apply()
            created
        }
    }

    init {
        scope.launch {
            combine(
                syncDao.accounts(),
                syncDao.conflicts(),
                libraryDao.playlists(),
                libraryDao.entryCounts(),
                combine(musicDao.songs("favorite"), settings.state) { favorites, current ->
                    favorites.size to current.cookies.count { cookie -> cookie.value.isNotBlank() }
                },
            ) { accounts, conflicts, playlists, counts, extras ->
                Derived(
                    account = accounts.firstOrNull(),
                    conflicts = conflicts,
                    playlistCount = playlists.size,
                    trackCount = counts.sumOf { it.total },
                    favoritesCount = extras.first,
                    cookieCount = extras.second,
                )
            }.collect { derived ->
                _state.update { current ->
                    val account = derived.account
                    val status = when {
                        account == null -> SyncStatus.NoAccount
                        current.status == SyncStatus.Syncing -> SyncStatus.Syncing
                        current.status == SyncStatus.Error -> SyncStatus.Error
                        derived.conflicts.isNotEmpty() -> SyncStatus.NeedsAttention
                        else -> SyncStatus.Idle
                    }
                    current.copy(
                        account = account,
                        providerLabel = account?.let { providers[it.provider]?.label ?: it.provider }.orEmpty(),
                        status = status,
                        conflicts = derived.conflicts.map(::toConflictUi),
                        playlistCount = derived.playlistCount,
                        trackCount = derived.trackCount,
                        favoritesCount = derived.favoritesCount,
                        cookieCount = derived.cookieCount,
                    )
                }
            }
        }
        scope.launch {
            webDavAccounts.info.collect { info -> _state.update { it.copy(webDav = info) } }
        }
    }

    private data class Derived(
        val account: SyncAccountEntity?,
        val conflicts: List<SyncConflictEntity>,
        val playlistCount: Int,
        val trackCount: Int,
        val favoritesCount: Int,
        val cookieCount: Int,
    )

    fun requestSync(manual: Boolean) {
        scope.launch { runSync(manual, notify = true) }
    }

    suspend fun runSync(manual: Boolean, notify: Boolean = false): Boolean =
        withContext(Dispatchers.IO) { runSyncLocked(manual, notify) }

    // 快照编解码和合并都在内存里跑整份 JSON，大歌单库在电视上放到主线程会把界面卡到 ANR
    private suspend fun runSyncLocked(manual: Boolean, notify: Boolean): Boolean = mutex.withLock {
        val account = syncDao.accountOnce()
        if (account == null) {
            _state.update { it.copy(status = SyncStatus.NoAccount, phase = "", message = "", error = "") }
            if (manual) emit("还没有连接同步账户。", error = true)
            return@withLock false
        }
        if (!manual && !account.autoSync) return@withLock false
        if (pendingInitial != null) {
            if (manual) emit("请先完成首次合并方式的选择。", error = true)
            return@withLock false
        }
        val provider = providers[account.provider]
        if (provider == null) {
            fail("同步后端不可用：${account.provider}")
            return@withLock false
        }
        val token = credential(account.provider)
        if (token.isNullOrBlank()) {
            fail(missingCredentialMessage(account.provider))
            return@withLock false
        }
        if (manual) {
            authBlocked = null
        } else if (authBlocked == blockKey(account)) {
            return@withLock false
        }
        if (account.remoteId.isBlank()) {
            fail("同步账户缺少远端文件，请在设置中重新连接。")
            return@withLock false
        }
        if (syncDao.conflictsOnce().isNotEmpty()) {
            _state.update {
                it.copy(
                    status = SyncStatus.NeedsAttention,
                    phase = "",
                    message = "还有 ${syncDao.conflictsOnce().size} 个歌单需要处理冲突，处理前不会上传。",
                    error = "",
                )
            }
            if (manual) emit("请先处理同步冲突。", error = true)
            return@withLock false
        }

        _state.update {
            it.copy(
                status = SyncStatus.Syncing,
                phase = "正在读取云端文件",
                message = "",
                error = "",
            )
        }
        return@withLock try {
            val remoteFile = provider.read(token, account.remoteId)
            val remote = SyncJson.decode(remoteFile.content)
            val local = localSnapshot()
            val base = readBaseSnapshot(account.provider)?.let { raw ->
                runCatching { SyncJson.format.decodeFromString<SyncSnapshot>(raw) }.getOrNull()
            }
            if (base == null) {
                val remoteEmpty = !remote.hasUserData()
                val localEmpty = !local.hasUserData()
                when {
                    remoteEmpty && localEmpty -> {
                        saveAccount(account.copy(
                            accountLabel = account.accountLabel,
                            lastSyncedAt = System.currentTimeMillis(),
                            remoteRevision = remoteFile.revision,
                            remoteUrl = remoteFile.htmlUrl,
                        ))
                        saveBase(local, remoteFile.revision)
                        finish("同步已就绪")
                        true
                    }
                    remoteEmpty -> {
                        val uploaded = upload(provider, token, account, local, remoteFile)
                        saveBase(local, uploaded.revision)
                        saveAccount(account.copy(
                            lastSyncedAt = System.currentTimeMillis(),
                            remoteRevision = uploaded.revision,
                            remoteUrl = uploaded.htmlUrl,
                        ))
                        val aligned = reconcileAfterPush(provider, token, account, uploaded, local)
                        if (aligned) finish("已上传 ${local.summary()}")
                        aligned
                    }
                    localEmpty -> {
                        applySnapshot(remote, removeAbsent = true)
                        saveBase(remote, remoteFile.revision)
                        saveAccount(account.copy(
                            lastSyncedAt = System.currentTimeMillis(),
                            remoteRevision = remoteFile.revision,
                            remoteUrl = remoteFile.htmlUrl,
                        ))
                        finish("已从云端恢复 ${remote.summary()}")
                        true
                    }
                    else -> {
                        pendingInitial = PendingInitial(
                            providerId = account.provider,
                            accountLabel = account.accountLabel,
                            remoteId = account.remoteId,
                            remoteFile = remoteFile,
                            token = token,
                            local = local,
                            remote = remote,
                        )
                        _state.update {
                            it.copy(
                                status = SyncStatus.NeedsAttention,
                                phase = "",
                                initialMerge = initialPreview(
                                    provider = account.provider,
                                    providerLabel = provider.label,
                                    local = local,
                                    remote = remote,
                                ),
                                message = "本机和云端都有数据，请选择首次合并方式。",
                                error = "",
                            )
                        }
                        false
                    }
                }
            } else {
                _state.update { it.copy(phase = "正在合并歌单") }
                val result = SyncMerge.merge(base, local, remote)
                if (result.conflicts.isNotEmpty()) {
                    recordConflicts(result.conflicts)
                    if (result.playlists.isNotEmpty() || result.favorites.isNotEmpty() || result.cookies.isNotEmpty()) {
                        applySnapshot(
                            SyncSnapshot(
                                deviceId = deviceId,
                                playlists = result.playlists,
                                favorites = result.favorites,
                                cookies = result.cookies,
                                lxSources = result.lxSources,
                                sodaIdentity = result.sodaIdentity,
                                neteaseIdentity = result.neteaseIdentity,
                            ),
                            removeAbsent = false,
                            dirty = true,
                        )
                    }
                    saveAccount(account.copy(remoteRevision = remoteFile.revision, remoteUrl = remoteFile.htmlUrl))
                    _state.update {
                        it.copy(
                            status = SyncStatus.NeedsAttention,
                            phase = "",
                            message = "有 ${result.conflicts.size} 个歌单需要处理冲突，处理前不会上传。",
                            error = "",
                        )
                    }
                    if (notify) emit("发现 ${result.conflicts.size} 个同步冲突，请先处理。", error = true)
                    false
                } else if (snapshotSignature(local) == snapshotSignature(remote) && !remote.hasBoundTracks()) {
                    saveBase(remote, remoteFile.revision)
                    // 绑定歌单只同步绑定：平台刷新只会把它标脏，签名不变就不会上传，
                    // 这里和上传成功后一样把对得上的行清掉，免得一直显示「待同步」
                    markClean(local)
                    saveAccount(account.copy(
                        lastSyncedAt = System.currentTimeMillis(),
                        remoteRevision = remoteFile.revision,
                        remoteUrl = remoteFile.htmlUrl,
                    ))
                    pruneTombstones()
                    finish("已是最新")
                    true
                } else {
                    if (snapshotSignature(localSnapshot()) != snapshotSignature(local)) {
                        fail("同步过程中本机数据有新的修改，请再次同步。")
                        return@withLock false
                    }
                    var currentRemoteFile = remoteFile
                    var merged = SyncSnapshot(
                        deviceId = deviceId,
                        updatedAt = SyncTime.nowIso(),
                        playlists = result.playlists,
                        favorites = result.favorites,
                        cookies = result.cookies,
                        lxSources = result.lxSources,
                        sodaIdentity = result.sodaIdentity,
                        neteaseIdentity = result.neteaseIdentity,
                    )
                    var uploaded: RemoteFile? = null
                    var round = 0
                    while (uploaded == null) {
                        if (round++ >= MAX_PUSH_ROUNDS) {
                            fail("云端文件在同步期间持续变化，请稍后再试。")
                            return@withLock false
                        }
                        val latest = provider.read(token, account.remoteId)
                        if (!sameRemoteState(latest, currentRemoteFile)) {
                            // 云端在合并期间被其他设备更新：按最新内容重新合并，避免覆盖对方
                            val latestSnapshot = SyncJson.decode(latest.content)
                            val latestLocal = localSnapshot()
                            val again = SyncMerge.merge(base, latestLocal, latestSnapshot)
                            if (again.conflicts.isNotEmpty()) {
                                recordConflicts(again.conflicts)
                                if (again.playlists.isNotEmpty() || again.favorites.isNotEmpty() || again.cookies.isNotEmpty()) {
                                    applySnapshot(
                                        SyncSnapshot(
                                            deviceId = deviceId,
                                            playlists = again.playlists,
                                            favorites = again.favorites,
                                            cookies = again.cookies,
                                            lxSources = again.lxSources,
                                            sodaIdentity = again.sodaIdentity,
                                            neteaseIdentity = again.neteaseIdentity,
                                        ),
                                        removeAbsent = false,
                                        dirty = true,
                                    )
                                }
                                saveAccount(account.copy(remoteRevision = latest.revision, remoteUrl = latest.htmlUrl))
                                _state.update {
                                    it.copy(
                                        status = SyncStatus.NeedsAttention,
                                        phase = "",
                                        message = "有 ${again.conflicts.size} 个歌单需要处理冲突，处理前不会上传。",
                                        error = "",
                                    )
                                }
                                if (notify) emit("发现 ${again.conflicts.size} 个同步冲突，请先处理。", error = true)
                                return@withLock false
                            }
                            if (snapshotSignature(latestLocal) == snapshotSignature(latestSnapshot)) {
                                saveBase(latestSnapshot, latest.revision)
                                saveAccount(account.copy(
                                    lastSyncedAt = System.currentTimeMillis(),
                                    remoteRevision = latest.revision,
                                    remoteUrl = latest.htmlUrl,
                                ))
                                pruneTombstones()
                                finish("已是最新")
                                return@withLock true
                            }
                            merged = SyncSnapshot(
                                deviceId = deviceId,
                                updatedAt = SyncTime.nowIso(),
                                playlists = again.playlists,
                                favorites = again.favorites,
                                cookies = again.cookies,
                                lxSources = again.lxSources,
                                sodaIdentity = again.sodaIdentity,
                                neteaseIdentity = again.neteaseIdentity,
                            )
                            currentRemoteFile = latest
                            continue
                        }
                        applySnapshot(merged, removeAbsent = false, dirty = true)
                        _state.update { it.copy(phase = "正在上传数据") }
                        uploaded = try {
                            upload(provider, token, account, merged, latest)
                        } catch (error: SyncException) {
                            // WebDAV 的 If-Match 被拒：读完到写入之间云端又变了，下一轮重新读、重新合并
                            if (error.kind != SyncFailureKind.Precondition) throw error
                            null
                        }
                    }
                    val finalSnapshot = merged
                    val finalUpload = uploaded ?: return@withLock false
                    saveBase(finalSnapshot, finalUpload.revision)
                    saveAccount(account.copy(
                        lastSyncedAt = System.currentTimeMillis(),
                        remoteRevision = finalUpload.revision,
                        remoteUrl = finalUpload.htmlUrl,
                    ))
                    val aligned = reconcileAfterPush(provider, token, account, finalUpload, finalSnapshot)
                    pruneTombstones()
                    if (aligned) finish("已同步 ${finalSnapshot.summary()}")
                    aligned
                }
            }
        } catch (error: SyncException) {
            val message = if (error.kind == SyncFailureKind.Auth && account.provider == WebDavSyncProvider.ID) {
                authBlocked = blockKey(account)
                "WebDAV 密码不对或已失效，请在“同步位置 › WebDAV”里重新输入。"
            } else {
                error.message
            }
            fail(message)
            if (notify) emit(message, error = true)
            false
        } catch (error: Exception) {
            val message = error.message ?: "同步失败"
            fail(message)
            if (notify) emit(message, error = true)
            false
        }
    }

    /** SyncWorker 用：密码错了时别让 WorkManager 一直退避重试，等用户手动处理。 */
    fun waitingForCredentials(): Boolean {
        val account = _state.value.account ?: return false
        return authBlocked == blockKey(account)
    }

    private fun blockKey(account: SyncAccountEntity) = "${account.provider}|${account.remoteId}|${account.accountLabel}"

    suspend fun connect(providerId: String, token: String, remoteInput: String): Boolean =
        withContext(Dispatchers.IO) { connectInternal(providerId, token, remoteInput) }

    private suspend fun connectInternal(providerId: String, token: String, remoteInput: String): Boolean {
        val provider = providers[providerId] ?: run {
            emit("不支持的同步后端", error = true)
            return false
        }
        val webDav = providerId == WebDavSyncProvider.ID
        authBlocked = null
        _state.update {
            it.copy(
                status = SyncStatus.Syncing,
                phase = if (webDav) "正在连接 WebDAV" else "正在验证令牌",
                message = "",
                error = "",
                // 之前测的结果（比如输错密码那次）对新连接没有意义，别留在已连接卡片下面
                webDavCheck = WebDavCheckUi(),
            )
        }
        return try {
            val accountInfo = provider.validate(token)
            _state.update { it.copy(phase = "正在读取云端文件") }
            val local = localSnapshot()
            // WebDAV 的同步文件位置是固定的，不靠用户填 ID：先看目录里有没有
            var remoteId = (if (webDav) "" else extractRemoteId(remoteInput)).ifBlank { provider.locate(token) }
            var created: RemoteFile? = null
            if (remoteId.isBlank()) {
                _state.update { it.copy(phase = if (webDav) "正在创建同步文件" else "正在创建私人 ${provider.label}") }
                val content = encodeForUpload(local, providerId)
                created = try {
                    provider.create(token, content)
                } catch (error: SyncException) {
                    // If-None-Match: * 被拒：另一台设备恰好先建好了同步文件，按已有文件走首次合并
                    if (error.kind != SyncFailureKind.Precondition) throw error
                    null
                }
                if (created == null) {
                    remoteId = provider.locate(token).ifBlank {
                        throw SyncException(SyncFailureKind.Unknown, "云端同步文件状态异常，请稍后重试。")
                    }
                }
            }
            if (created != null) {
                val remoteFile = created
                saveCredential(providerId, token)
                syncDao.clearAccounts()
                syncDao.clearBases()
                syncDao.clearConflicts()
                saveAccount(
                    SyncAccountEntity(
                        provider = providerId,
                        remoteId = remoteFile.id,
                        fileName = provider.fileName,
                        lastSyncedAt = System.currentTimeMillis(),
                        remoteRevision = remoteFile.revision,
                        autoSync = true,
                        wifiOnly = false,
                        remoteUrl = remoteFile.htmlUrl,
                        accountLabel = accountInfo.login,
                        updatedAt = System.currentTimeMillis(),
                    )
                )
                saveBase(local, remoteFile.revision)
                markClean(local)
                finish("已连接 ${provider.label}")
                emit("已连接 ${provider.label}")
                scheduleAutoSync()
                true
            } else {
                val remoteFile = provider.read(token, remoteId)
                val remote = SyncJson.decode(remoteFile.content)
                val remoteEmpty = !remote.hasUserData()
                val localEmpty = !local.hasUserData()
                when {
                    remoteEmpty && localEmpty -> {
                        saveCredential(providerId, token)
                        syncDao.clearAccounts()
                        syncDao.clearBases()
                        syncDao.clearConflicts()
                        saveAccount(
                            SyncAccountEntity(
                                provider = providerId,
                                remoteId = remoteFile.id,
                                fileName = provider.fileName,
                                lastSyncedAt = System.currentTimeMillis(),
                                remoteRevision = remoteFile.revision,
                                remoteUrl = remoteFile.htmlUrl,
                                accountLabel = accountInfo.login,
                                updatedAt = System.currentTimeMillis(),
                            )
                        )
                        saveBase(remote, remoteFile.revision)
                        finish("已连接 ${provider.label}")
                        emit("已连接 ${provider.label}")
                        true
                    }
                    remoteEmpty -> {
                        saveCredential(providerId, token)
                        syncDao.clearAccounts()
                        syncDao.clearBases()
                        syncDao.clearConflicts()
                        val uploaded = provider.update(token, remoteFile.id, encodeForUpload(local, providerId), remoteFile.revision)
                        val newAccount = SyncAccountEntity(
                            provider = providerId,
                            remoteId = remoteFile.id,
                            fileName = provider.fileName,
                            lastSyncedAt = System.currentTimeMillis(),
                            remoteRevision = uploaded.revision,
                            remoteUrl = uploaded.htmlUrl,
                            accountLabel = accountInfo.login,
                            updatedAt = System.currentTimeMillis(),
                        )
                        saveAccount(newAccount)
                        saveBase(local, uploaded.revision)
                        markClean(local)
                        val aligned = reconcileAfterPush(provider, token, newAccount, uploaded, local)
                        if (aligned) {
                            finish("已上传本机数据")
                            emit("已连接 ${provider.label}，本机数据已上传")
                        }
                        true
                    }
                    localEmpty -> {
                        saveCredential(providerId, token)
                        syncDao.clearAccounts()
                        syncDao.clearBases()
                        syncDao.clearConflicts()
                        applySnapshot(remote, removeAbsent = true)
                        saveAccount(
                            SyncAccountEntity(
                                provider = providerId,
                                remoteId = remoteFile.id,
                                fileName = provider.fileName,
                                lastSyncedAt = System.currentTimeMillis(),
                                remoteRevision = remoteFile.revision,
                                remoteUrl = remoteFile.htmlUrl,
                                accountLabel = accountInfo.login,
                                updatedAt = System.currentTimeMillis(),
                            )
                        )
                        saveBase(remote, remoteFile.revision)
                        finish("已从云端恢复数据")
                        emit("已连接 ${provider.label}，已从云端恢复数据")
                        scheduleAutoSync()
                        true
                    }
                    else -> {
                        pendingInitial = PendingInitial(
                            providerId = providerId,
                            accountLabel = accountInfo.login,
                            remoteId = remoteFile.id,
                            remoteFile = remoteFile,
                            token = token,
                            local = local,
                            remote = remote,
                        )
                        _state.update {
                            it.copy(
                                status = SyncStatus.Idle,
                                phase = "",
                                initialMerge = initialPreview(
                                    provider = providerId,
                                    providerLabel = provider.label,
                                    local = local,
                                    remote = remote,
                                ),
                                message = "本机和云端都有数据，请选择首次合并方式。",
                                error = "",
                            )
                        }
                        false
                    }
                }
            }
        } catch (error: SyncException) {
            fail(error.message)
            emit(error.message, error = true)
            false
        } catch (error: Exception) {
            val message = error.message ?: "连接失败"
            fail(message)
            emit(message, error = true)
            false
        }
    }

    suspend fun resolveInitial(strategy: SyncStrategy): Boolean =
        withContext(Dispatchers.IO) { resolveInitialLocked(strategy) }

    private suspend fun resolveInitialLocked(strategy: SyncStrategy): Boolean = mutex.withLock {
        val pending = pendingInitial ?: return@withLock false
        if (!ensureBackup()) return@withLock false
        _state.update { it.copy(status = SyncStatus.Syncing, phase = "正在合并本机与云端", error = "", message = "") }
        return@withLock try {
            val provider = providers[pending.providerId]
                ?: throw SyncException(SyncFailureKind.Unknown, "同步后端不可用")
            val build = { remote: SyncSnapshot ->
                val content = SyncMerge.applyStrategy(pending.local, remote, strategy)
                SyncSnapshot(
                    deviceId = deviceId,
                    updatedAt = SyncTime.nowIso(),
                    playlists = content.playlists,
                    favorites = content.favorites,
                    cookies = content.cookies,
                    lxSources = content.lxSources,
                    sodaIdentity = content.sodaIdentity,
                    neteaseIdentity = content.neteaseIdentity,
                )
            }
            var remoteFile = pending.remoteFile
            var merged = build(pending.remote)
            var uploaded: RemoteFile? = null
            var round = 0
            while (uploaded == null) {
                uploaded = try {
                    provider.update(pending.token, pending.remoteId, encodeForUpload(merged, pending.providerId), remoteFile.revision)
                } catch (error: SyncException) {
                    // 选合并方式期间云端被别的设备改了（WebDAV 412）：按最新的云端重新套一遍所选方式。
                    // 先传后写本机，传不上时本机歌单保持原样
                    if (error.kind != SyncFailureKind.Precondition || ++round >= MAX_PUSH_ROUNDS) throw error
                    remoteFile = provider.read(pending.token, pending.remoteId)
                    merged = build(SyncJson.decode(remoteFile.content))
                    null
                }
            }
            val pushed = uploaded ?: return@withLock false
            if (strategy == SyncStrategy.Remote) {
                db.withTransaction { libraryDao.clearPlaylists() }
            }
            applySnapshot(merged, removeAbsent = strategy == SyncStrategy.Remote)
            syncDao.clearAccounts()
            syncDao.clearBases()
            syncDao.clearConflicts()
            saveCredential(pending.providerId, pending.token)
            val initialAccount = SyncAccountEntity(
                provider = pending.providerId,
                remoteId = pending.remoteId,
                fileName = provider.fileName,
                lastSyncedAt = System.currentTimeMillis(),
                remoteRevision = pushed.revision,
                remoteUrl = pushed.htmlUrl,
                accountLabel = pending.accountLabel,
                updatedAt = System.currentTimeMillis(),
            )
            saveAccount(initialAccount)
            saveBase(merged, pushed.revision)
            pendingInitial = null
            val aligned = reconcileAfterPush(provider, pending.token, initialAccount, pushed, merged)
            if (aligned) {
                finish("首次合并完成")
                emit("首次合并完成，已同步 ${merged.summary()}")
            }
            scheduleAutoSync()
            aligned
        } catch (error: Exception) {
            fail(error.message ?: "首次合并失败")
            emit(error.message ?: "首次合并失败", error = true)
            false
        }
    }

    suspend fun resolveConflict(playlistId: String, strategy: SyncStrategy): Boolean =
        withContext(Dispatchers.IO) { resolveConflictInternal(playlistId, strategy) }

    private suspend fun resolveConflictInternal(playlistId: String, strategy: SyncStrategy): Boolean {
        val conflict = syncDao.conflictsOnce().firstOrNull { it.playlistId == playlistId } ?: return false
        if (!ensureBackup()) return false
        val local = SyncJson.decodePlaylist(conflict.localSnapshot)
        val remote = SyncJson.decodePlaylist(conflict.remoteSnapshot)
        val resolved = SyncMerge.resolve(local, remote, strategy)
        var boundStale = false
        val remaining = try {
            mutex.withLock {
                db.withTransaction {
                    if (resolved == null) {
                        libraryDao.deletePlaylist(playlistId)
                    } else {
                        boundStale = applyPlaylist(resolved, dirty = true)
                        libraryDao.markDirty(playlistId, System.currentTimeMillis())
                    }
                    syncDao.deleteConflict(playlistId)
                }
                syncDao.conflictsOnce().size
            }
        } catch (error: Exception) {
            emit(error.message ?: "处理冲突失败", error = true)
            return false
        }
        resolved?.let { applyLocalRefs(SyncRefMerge.index(listOf(it), emptyList()).values) }
        if (boundStale) onBoundPlaylistsStale?.invoke()
        if (remaining > 0) {
            _state.update {
                it.copy(
                    status = SyncStatus.NeedsAttention,
                    message = "还有 $remaining 个冲突需要处理。",
                )
            }
            return true
        }
        return pushResolved()
    }

    private suspend fun pushResolved(): Boolean = mutex.withLock {
        val account = syncDao.accountOnce() ?: return@withLock false
        if (syncDao.conflictsOnce().isNotEmpty()) return@withLock false
        val provider = providers[account.provider] ?: run {
            fail("同步后端不可用：${account.provider}")
            return@withLock false
        }
        val token = credential(account.provider)
        if (token.isNullOrBlank()) {
            fail(missingCredentialMessage(account.provider))
            return@withLock false
        }
        _state.update {
            it.copy(
                status = SyncStatus.Syncing,
                phase = "正在上传冲突处理结果",
                message = "",
                error = "",
            )
        }
        return@withLock try {
            val remoteFile = provider.read(token, account.remoteId)
            if (account.remoteRevision.isNotBlank() && remoteFile.revision.isNotBlank() &&
                remoteFile.revision != account.remoteRevision
            ) {
                fail("云端文件在冲突处理期间又发生变化，请重新同步。")
                emit("云端文件已变化，请重新同步。", error = true)
                return@withLock false
            }
            val local = localSnapshot()
            val uploaded = try {
                upload(provider, token, account, local, remoteFile)
            } catch (error: SyncException) {
                if (error.kind != SyncFailureKind.Precondition) throw error
                fail("云端文件在冲突处理期间又发生变化，请重新同步。")
                emit("云端文件已变化，请重新同步。", error = true)
                return@withLock false
            }
            saveBase(local, uploaded.revision)
            saveAccount(
                account.copy(
                    lastSyncedAt = System.currentTimeMillis(),
                    remoteRevision = uploaded.revision,
                    remoteUrl = uploaded.htmlUrl,
                )
            )
            val aligned = reconcileAfterPush(provider, token, account, uploaded, local)
            pruneTombstones()
            if (aligned) {
                finish("冲突已处理，已同步 ${local.playlists.count { it.deletedAt == null }} 个歌单")
                emit("冲突已处理并完成同步")
            }
            aligned
        } catch (error: SyncException) {
            fail(error.message)
            emit(error.message, error = true)
            false
        } catch (error: Exception) {
            val message = error.message ?: "冲突处理结果上传失败"
            fail(message)
            emit(message, error = true)
            false
        }
    }

    suspend fun setAutoSync(enabled: Boolean) {
        val account = syncDao.accountOnce() ?: return
        syncDao.putAccount(account.copy(autoSync = enabled, updatedAt = System.currentTimeMillis()))
        if (enabled) onLocalChange()
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        val account = syncDao.accountOnce() ?: return
        syncDao.putAccount(account.copy(wifiOnly = enabled, updatedAt = System.currentTimeMillis()))
    }

    suspend fun disconnect() {
        pendingInitial = null
        authBlocked = null
        // 只删同步要用的凭据：WebDAV 账号还被上传用着时保留（见 removeCredential）
        providers.keys.forEach(::removeCredential)
        syncDao.clearAccounts()
        syncDao.clearBases()
        syncDao.clearConflicts()
        BackgroundWork.get(context)?.cancelUniqueWork(WORK_NAME)
        _state.update {
            it.copy(
                account = null,
                providerLabel = "",
                status = SyncStatus.NoAccount,
                phase = "",
                message = "同步已断开，本机歌单保留。",
                error = "",
                conflicts = emptyList(),
                initialMerge = null,
                webDavCheck = WebDavCheckUi(),
            )
        }
    }

    fun cancelInitial() {
        val pending = pendingInitial
        pendingInitial = null
        if (pending != null) scope.launch {
            if (syncDao.account(pending.providerId) == null) {
                removeCredential(pending.providerId)
            }
        }
        _state.update {
            it.copy(
                initialMerge = null,
                status = if (it.account == null) SyncStatus.NoAccount else SyncStatus.Idle,
                message = "",
            )
        }
    }

    // ---------- WebDAV ----------

    /**
     * 补全表单草稿：
     * - 密码留空、地址和用户名又和已保存的一样时沿用已保存的密码：改个目录或证书开关
     *   不用再把应用密码翻出来重输一遍；
     * - 草稿没带证书（没先测试）、又是同一台服务器时，拿本机记下的那张来比，
     *   证书变了就停下，不会因为重新填了一遍表单就悄悄换成新证书。
     */
    fun resolveWebDavDraft(draft: WebDavAccount): WebDavAccount {
        var resolved = draft.normalized()
        val saved = webDavAccounts.load() ?: return resolved
        if (resolved.password.isEmpty() && saved.serverUrl == resolved.serverUrl && saved.username == resolved.username) {
            resolved = resolved.copy(password = saved.password)
        }
        if (resolved.trustSelfSigned && resolved.pinnedCertificate == null && saved.sameEndpoint(resolved)) {
            resolved = resolved.copy(pinnedCertificate = saved.pinnedCertificate).normalized()
        }
        return resolved
    }

    /**
     * 打开“信任自签名证书”时，带密码的请求之前先只握手读一次证书（WebDavClient.probeCertificate），
     * 和本机记下的比一比。没开开关或是 http 地址时返回 null，照常走系统校验。
     */
    private suspend fun inspectCertificate(account: WebDavAccount): WebDavTrust.Decision? {
        if (!account.trustSelfSigned || account.baseUrl?.isHttps != true) return null
        return WebDavTrust.decide(account.pinnedCertificate, webDavProvider.probeCertificate(account))
    }

    suspend fun connectWebDav(draft: WebDavAccount): Boolean =
        withContext(Dispatchers.IO) { connectWebDavInternal(draft) }

    private suspend fun connectWebDavInternal(draft: WebDavAccount): Boolean {
        var account = resolveWebDavDraft(draft)
        if (account.trustSelfSigned && account.baseUrl?.isHttps == true) {
            _state.update {
                it.copy(status = SyncStatus.Syncing, phase = "正在读取服务器证书", message = "", error = "", webDavCheck = WebDavCheckUi())
            }
            val decision = try {
                inspectCertificate(account)
            } catch (error: CancellationException) {
                throw error
            } catch (error: WebDavException) {
                return failWebDav(WebDavMessages.describe(error, account))
            }
            when (decision) {
                // 用户没看过的新证书不钉：回去点“测试连接”核对，再点“信任新证书”
                is WebDavTrust.Decision.Changed -> return failWebDav(
                    WebDavMessages.describe(WebDavException(WebDavErrorKind.CertificateChanged, ""), account),
                )
                // 第一次连（含电视扫码）就记下这次读到的那张，连上以后卡片上会显示它的指纹
                is WebDavTrust.Decision.Trust -> account = account.copy(pinnedCertificate = decision.certificate)
                null -> Unit
            }
        }
        // 已经连着同一个位置，只是服务器上改了密码或者换了证书：同步文件和基线都还是那一份，
        // 换上新密码 / 新指纹接着同步就行，不必重走一遍首次合并
        val current = syncDao.accountOnce()
        val saved = webDavAccounts.load()
        if (current?.provider == WebDavSyncProvider.ID && saved != null &&
            saved.locationKey() == account.locationKey() &&
            current.remoteId == account.pathInDirectory(WebDavSyncProvider.FILE_NAME)
        ) {
            return updateWebDavAccount(account)
        }
        return connect(WebDavSyncProvider.ID, account.encode(), "")
    }

    private fun failWebDav(message: String): Boolean {
        fail(message)
        emit(message, error = true)
        return false
    }

    private suspend fun updateWebDavAccount(account: WebDavAccount): Boolean {
        _state.update {
            it.copy(status = SyncStatus.Syncing, phase = "正在连接 WebDAV", message = "", error = "", webDavCheck = WebDavCheckUi())
        }
        return try {
            // 先用新密码 / 新指纹访问一次，对了才存，免得把错的覆盖掉原来那个
            webDavProvider.validate(account.encode())
            webDavAccounts.save(account)
            authBlocked = null
            runSync(manual = true, notify = true)
        } catch (error: CancellationException) {
            throw error
        } catch (error: SyncException) {
            fail(error.message)
            emit(error.message, error = true)
            false
        }
    }

    /** 测试连接；[draft] 为 null 时测本机已保存的账号（已连接卡片上的“测试连接”）。 */
    fun testWebDav(draft: WebDavAccount?) {
        scope.launch(Dispatchers.IO) {
            val account = draft?.let(::resolveWebDavDraft) ?: webDavAccounts.load()
            if (account == null) {
                _state.update {
                    it.copy(webDavCheck = WebDavCheckUi(ok = false, message = "本机没有保存 WebDAV 账号，请重新连接。"))
                }
                return@launch
            }
            val target = account.locationKey()
            val saved = draft == null
            _state.update {
                it.copy(webDavCheck = WebDavCheckUi(running = true, message = "正在测试…", target = target, saved = saved))
            }
            val result = try {
                when (val decision = inspectCertificate(account)) {
                    is WebDavTrust.Decision.Changed -> WebDavCheckUi(
                        ok = false,
                        message = WebDavMessages.certificateChanged(decision.observed),
                        target = target,
                        saved = saved,
                        certificate = decision.observed,
                        certificateChanged = true,
                    )
                    else -> {
                        val certificate = (decision as? WebDavTrust.Decision.Trust)?.certificate
                        val pinnedBefore = certificate != null && account.pinnedCertificate?.sha256 == certificate.sha256
                        val client = webDavProvider.client(account.copy(pinnedCertificate = certificate ?: account.pinnedCertificate))
                        // 已连接的账号本来就在用那个同步文件，不用再提示“连接时会让你选合并方式”
                        val lookFor = if (saved) null else WebDavSyncProvider.FILE_NAME
                        val check = client.check(account.normalizedDirectory, lookFor = lookFor)
                        WebDavCheckUi(
                            ok = check.ok,
                            message = WebDavMessages.checkSummary(check, account, certificate, pinnedBefore),
                            target = target,
                            saved = saved,
                            certificate = certificate,
                        )
                    }
                }
            } catch (error: WebDavException) {
                WebDavCheckUi(ok = false, message = WebDavMessages.describe(error, account), target = target, saved = saved)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                WebDavCheckUi(ok = false, message = error.message ?: "测试失败", target = target, saved = saved)
            }
            // 测试期间又开始了另一次测试时，只认最后那次
            _state.update { current ->
                val pending = current.webDavCheck
                if (pending.running && pending.target == target && pending.saved == saved) current.copy(webDavCheck = result) else current
            }
        }
    }

    /**
     * 只给“上传到 WebDAV”用的账号（设置 › 本地音乐 › WebDAV 服务器）：先做一遍和“测试连接”一样的读写检查，
     * 通过了才存，并记成“上传在用”（断开同步时不删）。不碰同步位置：同步正连着 WebDAV 时表单走 [connectWebDav]，
     * 账号只有一份。返回失败说明，成功返回空串。
     */
    suspend fun saveWebDavStorage(draft: WebDavAccount): String =
        withContext(Dispatchers.IO) { saveWebDavStorageInternal(draft) }

    private suspend fun saveWebDavStorageInternal(draft: WebDavAccount): String {
        if (syncDao.accountOnce()?.provider == WebDavSyncProvider.ID) {
            return "音乐库同步正在用 WebDAV，请在“音乐库同步”里修改这个账号。"
        }
        var account = resolveWebDavDraft(draft)
        return try {
            var certificate: WebDavCertificate? = null
            when (val decision = inspectCertificate(account)) {
                is WebDavTrust.Decision.Changed -> return WebDavMessages.certificateChanged(decision.observed)
                is WebDavTrust.Decision.Trust -> {
                    certificate = decision.certificate
                    account = account.copy(pinnedCertificate = decision.certificate)
                }
                null -> Unit
            }
            val check = webDavProvider.client(account).check(account.normalizedDirectory, lookFor = null)
            if (!check.ok) return WebDavMessages.checkSummary(check, account, certificate)
            webDavAccounts.save(account)
            webDavAccounts.setUsedForStorage(true)
            ""
        } catch (error: CancellationException) {
            throw error
        } catch (error: WebDavException) {
            WebDavMessages.describe(error, account)
        } catch (error: Exception) {
            error.message ?: "保存失败"
        }
    }

    /**
     * 不再用 WebDAV 放歌：同步还在用这个账号时只取消“上传在用”，账号留给同步；否则连密码一起删掉。
     * 已经传上去的文件和这台设备上记的云端位置都不动。
     */
    suspend fun removeWebDavStorage() {
        if (syncDao.accountOnce()?.provider == WebDavSyncProvider.ID) {
            webDavAccounts.setUsedForStorage(false)
        } else {
            webDavAccounts.clear()
        }
    }

    private fun credential(providerId: String): String? =
        if (providerId == WebDavSyncProvider.ID) webDavAccounts.load()?.encode() else secretStore.token(providerId)

    /** 连接成功后保存新位置的凭据，并清掉旧位置留下的：换了同步位置，旧令牌在本机没有用处了。 */
    private fun saveCredential(providerId: String, credential: String) {
        if (providerId == WebDavSyncProvider.ID) {
            val account = WebDavAccount.decode(credential)
                ?: throw SyncException(SyncFailureKind.Auth, "WebDAV 账号信息不完整，请重新连接。")
            webDavAccounts.save(account)
        } else {
            secretStore.saveToken(providerId, credential)
        }
        providers.keys.filter { it != providerId }.forEach(::removeCredential)
    }

    private fun removeCredential(providerId: String) {
        if (providerId == WebDavSyncProvider.ID) {
            // 上传还在用这个 WebDAV 账号时只解除同步，账号留给上传，在“设置 › 本地音乐”里单独删除
            if (!webDavAccounts.usedForStorage) webDavAccounts.clear()
        } else {
            secretStore.removeToken(providerId)
        }
    }

    private fun missingCredentialMessage(providerId: String): String =
        if (providerId == WebDavSyncProvider.ID) "本机没有 WebDAV 账号了，请在“同步位置 › WebDAV”里重新连接。"
        else "同步令牌已失效，请在设置中重新连接。"

    suspend fun export(uri: Uri): Boolean = withContext(Dispatchers.IO) { exportInternal(uri) }

    private suspend fun exportInternal(uri: Uri): Boolean = try {
        // 整库备份是换机用的：绑定歌单也带上完整镜像，对方不连平台也能看到内容
        val snapshot = localSnapshot(includeDeleted = false, includeBoundTracks = true).copy(
            deviceId = deviceId,
            updatedAt = SyncTime.nowIso(),
        )
        context.contentResolver.openOutputStream(uri)?.use { output ->
            output.write(SyncJson.encode(snapshot).toByteArray(Charsets.UTF_8))
        } ?: error("无法写入所选文件")
        emit("已导出 ${snapshot.summary()}")
        true
    } catch (error: Exception) {
        emit(error.message ?: "导出失败", error = true)
        false
    }

    suspend fun import(uri: Uri, strategy: SyncStrategy = SyncStrategy.Merge): Boolean =
        withContext(Dispatchers.IO) { importInternal(uri, strategy) }

    private suspend fun importInternal(uri: Uri, strategy: SyncStrategy): Boolean {
        val raw = try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                input.readBytes().toString(Charsets.UTF_8)
            } ?: error("无法读取所选文件")
        } catch (error: Exception) {
            emit(error.message ?: "导入失败", error = true)
            return false
        }
        return importText(raw, strategy)
    }

    /** 整库备份的正文（已经读出来、认出是同步文件的）按 [strategy] 合并进本机；从文件导入先嗅探再走这里。 */
    suspend fun importText(raw: String, strategy: SyncStrategy = SyncStrategy.Merge): Boolean = try {
        val remote = SyncJson.decode(raw)
        if (strategy == SyncStrategy.Remote && !ensureBackup()) return false
        val local = localSnapshot()
        val content = SyncMerge.applyStrategy(local, remote, strategy)
        val snapshot = SyncSnapshot(
            deviceId = deviceId,
            updatedAt = SyncTime.nowIso(),
            playlists = content.playlists,
            favorites = content.favorites,
            cookies = content.cookies,
            lxSources = content.lxSources,
            sodaIdentity = content.sodaIdentity,
            neteaseIdentity = content.neteaseIdentity,
        )
        if (strategy == SyncStrategy.Remote) {
            db.withTransaction { libraryDao.clearPlaylists() }
        }
        applySnapshot(snapshot, removeAbsent = strategy == SyncStrategy.Remote, dirty = true)
        emit("已导入 ${snapshot.summary()}")
        onLocalChange()
        true
    } catch (error: SyncException) {
        emit(error.message, error = true)
        false
    } catch (error: Exception) {
        emit(error.message ?: "导入失败", error = true)
        false
    }

    /** 本机一有修改就短暂防抖后立即同步，不再等 WorkManager 的 30 秒延迟。 */
    fun onLocalChange() {
        localChangeJob?.cancel()
        localChangeJob = scope.launch {
            delay(LOCAL_CHANGE_DEBOUNCE_MS)
            // 用独立协程执行同步：后续修改只会取消防抖计时，不会打断正在进行的同步
            scope.launch {
                val account = syncDao.accountOnce() ?: return@launch
                if (!account.autoSync) return@launch
                if (!networkAllowsSync(account.wifiOnly)) {
                    scheduleAutoSync()
                    return@launch
                }
                val success = runSync(manual = false, notify = false)
                // 离线或服务端临时失败时交给带网络约束的 WorkManager 重试
                if (!success && state.value.status == SyncStatus.Error) scheduleAutoSync()
            }
        }
    }

    fun scheduleAutoSync() {
        scope.launch {
            val account = syncDao.accountOnce() ?: return@launch
            if (!account.autoSync) return@launch
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(
                    if (account.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
                )
                .build()
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setInitialDelay(30, TimeUnit.SECONDS)
                .setConstraints(constraints)
                .build()
            BackgroundWork.get(context)?.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }

    fun syncIfStaleOnForeground() {
        scope.launch {
            val account = syncDao.accountOnce() ?: return@launch
            if (!account.autoSync || syncDao.conflictsOnce().isNotEmpty()) return@launch
            val stale = System.currentTimeMillis() - account.lastSyncedAt > 15 * 60 * 1000
            if (!stale) return@launch
            if (!networkAllowsSync(account.wifiOnly)) {
                scheduleAutoSync()
                return@launch
            }
            runSync(manual = false, notify = false)
        }
    }

    /** 进入同步 / 音乐库 / 平台账号页面时拉取一次，避免两台设备长时间停在不同版本。 */
    fun syncIfStaleOnScreen() {
        scope.launch {
            val account = syncDao.accountOnce() ?: return@launch
            if (!account.autoSync || pendingInitial != null) return@launch
            if (syncDao.conflictsOnce().isNotEmpty()) return@launch
            if (!shouldPullOnScreen(account.lastSyncedAt, System.currentTimeMillis())) return@launch
            if (!networkAllowsSync(account.wifiOnly)) {
                scheduleAutoSync()
                return@launch
            }
            runSync(manual = false, notify = false)
        }
    }

    private fun networkAllowsSync(wifiOnly: Boolean): Boolean {
        if (!wifiOnly) return true
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun encodeForUpload(snapshot: SyncSnapshot, providerId: String): String {
        val content = SyncJson.encode(snapshot.copy(deviceId = deviceId, updatedAt = SyncTime.nowIso()))
        val bytes = content.toByteArray(Charsets.UTF_8).size
        val limit = SyncSizeBudget.hardLimitFor(providerId)
        if (bytes > limit) {
            val reason = if (providerId == WebDavSyncProvider.ID) {
                "同步文件超过 ${limit / (1024 * 1024)} MB"
            } else {
                "同步文件超过 ${limit / 1024} KB，Gist / Gitee 对这么大的文件只返回截断内容"
            }
            throw SyncException(
                SyncFailureKind.Unknown,
                "$reason，已停止自动上传。请导出本机备份并整理掉不用的歌单后再同步。",
            )
        }
        // 超过 1 MB 只提示，照常上传：本地歌多了文件指纹和云端位置，体积变大是正常的
        _state.update { it.copy(sizeNotice = SyncSizeBudget.warning(bytes)) }
        return content
    }

    private suspend fun ensureBackup(): Boolean {
        // 处理前备份要能整份回滚：绑定歌单的镜像也带上
        val snapshot = localSnapshot(includeDeleted = false, includeBoundTracks = true)
        if (!snapshot.hasUserData()) return true
        return try {
            withContext(Dispatchers.IO) {
                val directory = File(context.filesDir, "backups").apply { mkdirs() }
                val file = File(directory, "mymusic-${System.currentTimeMillis()}.json")
                file.writeText(SyncJson.encode(snapshot), Charsets.UTF_8)
                directory.listFiles()
                    ?.sortedByDescending { it.lastModified() }
                    ?.drop(10)
                    ?.forEach { old -> old.delete() }
            }
            emit("已在本机创建处理前备份（${snapshot.summary()}）")
            true
        } catch (error: Exception) {
            fail("无法创建本机备份，已取消本次操作：${error.message ?: "存储不可写"}")
            emit("无法创建本机备份，操作已取消。", error = true)
            false
        }
    }

    private suspend fun localSnapshot(
        includeDeleted: Boolean = true,
        includeBoundTracks: Boolean = false,
    ): SyncSnapshot {
        val cookieSnapshot = settings.cookieSnapshot()
        val sodaIdentity = settings.sodaIdentitySnapshot().toSyncSodaIdentity()
        val neteaseIdentity = settings.neteaseWeblogDeviceSnapshot().toSyncNeteaseIdentity()
        val playlists = libraryDao.allPlaylistsOnce()
        val entries = libraryDao.allEntriesOnce()
        val favorites = musicDao.songsOnce("favorite")
        // 只给加进歌单、收藏的本地歌取线索：整个本地库不进同步文件（设计稿第 08 节“体积”）
        val live = playlists.filter { it.deletedAt == null }.map { it.id }.toHashSet()
        val localKeys = (entries.filter { it.playlistId in live }.map { it.songKey } + favorites.map { it.key })
            .filter { it.startsWith("$LOCAL_TRACK_PROVIDER:") }
            .toSet()
        val refs = if (localKeys.isEmpty()) emptyMap() else localRefs?.snapshotRefs(localKeys).orEmpty()
        return buildSnapshot(
            playlists = playlists,
            entries = entries,
            deviceId = deviceId,
            includeDeleted = includeDeleted,
            favorites = favorites,
            favoriteTombstones = musicDao.tombstones("favorite"),
            cookies = cookieSnapshot.cookies,
            cookieUpdatedAt = cookieSnapshot.updatedAt,
            localRefs = refs,
            lxSources = lxStore?.snapshot().orEmpty(),
            sodaIdentity = sodaIdentity,
            neteaseIdentity = neteaseIdentity,
            includeBoundTracks = includeBoundTracks,
        )
    }

    /** 没生成过登录身份（两个字段不全）就不进同步文件，老客户端看到 null 会忽略。 */
    private fun SodaIdentitySnapshot.toSyncSodaIdentity(): SyncSodaIdentity? {
        if (deviceId.isBlank() || installId.isBlank()) return null
        return SyncSodaIdentity(
            deviceId = deviceId,
            installId = installId,
            reportDeviceId = reportDeviceId,
            updatedAt = SyncTime.toIso(if (updatedAt > 0L) updatedAt else System.currentTimeMillis()),
        )
    }

    /** 没生成过就不进同步文件，老客户端看到 null 会忽略。 */
    private fun NeteaseIdentitySnapshot.toSyncNeteaseIdentity(): SyncNeteaseIdentity? {
        if (deviceId.isBlank()) return null
        return SyncNeteaseIdentity(
            deviceId = deviceId,
            updatedAt = SyncTime.toIso(if (updatedAt > 0L) updatedAt else System.currentTimeMillis()),
        )
    }

    private suspend fun applySnapshot(
        snapshot: SyncSnapshot,
        removeAbsent: Boolean,
        dirty: Boolean = false,
    ) {
        var boundStale = false
        db.withTransaction {
            val activeIds = snapshot.playlists.map { it.id }.toSet()
            if (removeAbsent) {
                libraryDao.playlistsOnce()
                    .filterNot { it.id in activeIds }
                    .forEach { libraryDao.deletePlaylist(it.id) }
            }
            snapshot.playlists.forEach { playlist ->
                if (applyPlaylist(playlist, dirty = dirty)) boundStale = true
            }
        }
        applyFavorites(snapshot.favorites, removeAbsent)
        applyCookies(snapshot.cookies, removeAbsent)
        applySodaIdentity(snapshot.sodaIdentity)
        applyNeteaseIdentity(snapshot.neteaseIdentity)
        applyLocalRefs(SyncRefMerge.index(snapshot).values)
        applyLxSources(snapshot.lxSources, removeAbsent)
        if (boundStale) onBoundPlaylistsStale?.invoke()
    }

    /**
     * 洛雪音源写回本机。脚本正文在同步文件里，所以换一台设备也能直接播放；
     * 老文件没有这一块（或这台设备没接音源库）时什么都不做。
     */
    private suspend fun applyLxSources(sources: List<SyncLxSource>, removeAbsent: Boolean) {
        val target = lxStore ?: return
        try {
            target.apply(sources, removeAbsent)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            com.github.mytv.music.AppLog.w("Sync", "洛雪音源写回失败：${error.javaClass.simpleName}: ${error.message}")
        }
    }

    /**
     * 合并好的本地歌线索写回本地音乐库。失败不影响歌单本身（歌单已经写好了），下次同步还会再写；
     * 记一条日志就够，不把整次同步判成失败。
     */
    private suspend fun applyLocalRefs(tracks: Collection<SyncTrack>) {
        if (tracks.isEmpty()) return
        val target = localRefs ?: return
        try {
            target.applyRefs(tracks)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            com.github.mytv.music.AppLog.w("Sync", "本地歌线索写回失败：${error.javaClass.simpleName}: ${error.message}")
        }
    }

    private suspend fun applyFavorites(favorites: List<SyncFavorite>, removeAbsent: Boolean) {
        val active = favorites.filter { it.deletedAt == null }.associateBy { it.key }
        if (removeAbsent) {
            musicDao.songsOnce("favorite")
                .filterNot { it.key in active }
                .forEach { record -> musicDao.remove("favorite", record.key) }
            musicDao.tombstones("favorite").forEach { tombstone ->
                musicDao.clearTombstone("favorite", tombstone.key)
            }
        }
        favorites.forEach { favorite ->
            if (favorite.deletedAt != null) {
                val deletedAt = SyncTime.toMillis(favorite.deletedAt).takeIf { it > 0 } ?: System.currentTimeMillis()
                musicDao.remove("favorite", favorite.key)
                musicDao.saveTombstone(SavedSongTombstone(favorite.key, "favorite", deletedAt))
            } else {
                val song = favorite.track?.toSong() ?: return@forEach
                val addedAt = SyncTime.toMillis(favorite.addedAt).takeIf { it > 0 } ?: System.currentTimeMillis()
                musicDao.clearTombstone("favorite", favorite.key)
                musicDao.save(
                    SavedSong(
                        key = favorite.key,
                        bucket = "favorite",
                        payload = SyncJson.format.encodeToString(Song.serializer(), song),
                        updatedAt = addedAt,
                    )
                )
            }
        }
    }

    private suspend fun applyCookies(cookies: List<SyncCookie>, removeAbsent: Boolean) {
        val active = mutableMapOf<String, String>()
        val updatedAt = mutableMapOf<String, Long>()
        cookies.forEach { cookie ->
            val time = if (cookie.deletedAt != null) {
                SyncTime.toMillis(cookie.deletedAt)
            } else {
                SyncTime.toMillis(cookie.updatedAt)
            }
            updatedAt[cookie.provider] = time
            if (cookie.deletedAt == null && cookie.value.isNotBlank()) {
                active[cookie.provider] = cookie.value
            }
        }
        settings.applyCookies(active, updatedAt, removeAbsent)
    }

    /**
     * 汽水设备身份写回本机。它和登录 Cookie 是同一套凭据（护照按 device_id 风控、按它
     * 补发 odin_tt、会话也签给它，业务请求的设备指纹又是另一份），所以跟着 Cookie 一起
     * 同步；判新旧在合并层，这里只负责落盘。老同步文件没有这一项时什么都不做。
     */
    private suspend fun applySodaIdentity(identity: SyncSodaIdentity?) {
        if (identity == null || !identity.isUsable()) return
        val adopted = settings.adoptSodaIdentity(
            deviceId = identity.deviceId,
            installId = identity.installId,
            reportDeviceId = identity.reportDeviceId,
            updatedAt = SyncTime.toMillis(identity.updatedAt),
        )
        if (adopted) {
            com.github.mytv.music.AppLog.i("Sync", "已采用同步带来的汽水设备身份")
        }
    }

    /**
     * 网易云播放上报的设备号写回本机。它和 [com.github.mytv.music.data.SyncCookie] 里那条
     * 网易云 Cookie 是同一套凭据：这个值是拼进 Cookie 头和 MUSIC_U 一起发出去的，服务端
     * 按它把同一个账号的播放归并成「最近播放 / 听歌排行」；判新旧在合并层，这里只负责落盘。
     */
    private suspend fun applyNeteaseIdentity(identity: SyncNeteaseIdentity?) {
        if (identity == null || !identity.isUsable()) return
        val adopted = settings.adoptNeteaseWeblogDevice(
            deviceId = identity.deviceId,
            updatedAt = SyncTime.toMillis(identity.updatedAt),
        )
        if (adopted) {
            com.github.mytv.music.AppLog.i("Sync", "已采用同步带来的网易云上报设备号")
        }
    }

    /** 旧版同步文件里绑定歌单还带着镜像曲目：签名虽然一样，也要重写一次让云端文件瘦下来。 */
    private fun SyncSnapshot.hasBoundTracks(): Boolean =
        playlists.any { it.link?.bound == true && it.tracks.isNotEmpty() }

    private fun SyncSnapshot.hasUserData(): Boolean =
        playlists.any { it.deletedAt == null } ||
            favorites.any { it.deletedAt == null } ||
            cookies.any { it.deletedAt == null && it.value.isNotBlank() }

    private fun SyncSnapshot.summary(): String {
        val playlistCount = playlists.count { it.deletedAt == null }
        val favoriteCount = favorites.count { it.deletedAt == null }
        val cookieCount = cookies.count { it.deletedAt == null && it.value.isNotBlank() }
        return buildString {
            append("$playlistCount 个歌单")
            if (favoriteCount > 0) append("、$favoriteCount 首收藏")
            if (cookieCount > 0) append("、$cookieCount 个平台账号")
        }
    }

    private fun initialPreview(
        provider: String,
        providerLabel: String,
        local: SyncSnapshot,
        remote: SyncSnapshot,
    ) = InitialMergePreview(
        provider = provider,
        providerLabel = providerLabel,
        localPlaylists = local.playlists.count { it.deletedAt == null },
        localTracks = local.playlists.sumOf { it.tracks.size },
        remotePlaylists = remote.playlists.count { it.deletedAt == null },
        remoteTracks = remote.playlists.sumOf { it.tracks.size },
        localFavorites = local.favorites.count { it.deletedAt == null },
        remoteFavorites = remote.favorites.count { it.deletedAt == null },
        localCookies = local.cookies.count { it.deletedAt == null && it.value.isNotBlank() },
        remoteCookies = remote.cookies.count { it.deletedAt == null && it.value.isNotBlank() },
    )

    /** 返回 true 表示这是个绑定歌单、本机没有可用的镜像内容，需要马上去平台刷新一次。 */
    private suspend fun applyPlaylist(playlist: SyncPlaylist, dirty: Boolean): Boolean {
        val deletedAt = playlist.deletedAt?.let(SyncTime::toMillis)
        val createdAt = SyncTime.toMillis(playlist.createdAt).takeIf { it > 0 } ?: System.currentTimeMillis()
        val updatedAt = SyncTime.toMillis(playlist.updatedAt).takeIf { it > 0 } ?: System.currentTimeMillis()
        val existing = libraryDao.playlistOnce(playlist.id)
        // 绑定跟着歌单走：另一台设备编辑过（会自动解绑）或解除了绑定，本机也解绑，免得本机的定时刷新
        // 拿平台内容把那边加的歌冲掉。v2 文件不带绑定（linkKnown=false），沿用本机已有的
        val link = if (playlist.linkKnown) {
            playlist.link?.takeIf { it.bound }
        } else {
            existing?.takeIf { it.bound }?.let { SyncLink(it.linkProvider, it.linkId, it.linkCover) }
        }
        val sameLink = link != null && existing != null &&
            existing.linkProvider == link.provider && existing.linkId == link.id
        // 新版本同步文件里绑定歌单没有曲目：保留本机镜像，别把它清空。
        // 旧版本写下的文件仍带完整曲目，照旧覆盖。
        val keepMirror = link != null && playlist.tracks.isEmpty()
        val linkSyncedAt = when {
            link == null -> 0L
            // 同一绑定沿用本机的节流时间，内容新鲜度由本机自己的定时刷新负责
            !keepMirror -> if (sameLink) existing!!.linkSyncedAt else updatedAt
            sameLink -> existing!!.linkSyncedAt
            // 新绑定 / 换绑定：镜像还没有或不属于这个平台歌单，标成马上要刷新
            else -> 0L
        }
        libraryDao.putPlaylist(
            PlaylistEntity(
                id = playlist.id,
                name = playlist.name,
                createdAt = createdAt,
                updatedAt = updatedAt,
                dirty = dirty,
                deletedAt = deletedAt,
                linkProvider = link?.provider.orEmpty(),
                linkId = link?.id.orEmpty(),
                linkCover = link?.cover.orEmpty(),
                linkSyncedAt = linkSyncedAt,
            )
        )
        if (deletedAt != null) {
            libraryDao.clearEntries(playlist.id)
        } else if (!keepMirror) {
            libraryDao.replaceEntries(
                playlist.id,
                playlist.tracks.mapIndexed { index, track ->
                    PlaylistEntryEntity(
                        playlistId = playlist.id,
                        position = index,
                        songKey = track.key,
                        payload = SyncJson.format.encodeToString(Song.serializer(), track.toSong()),
                    )
                },
            )
        }
        return link != null && keepMirror && linkSyncedAt == 0L
    }

    /**
     * 推送成功后再读一次云端。如果其他设备在推送前后也写了，把最新内容合回本机并再推一次，
     * 避免本机停在旧 revision；云端若再次变化则继续合并，最多往返几轮。
     */
    private suspend fun reconcileAfterPush(
        provider: PlaylistSyncProvider,
        token: String,
        account: SyncAccountEntity,
        uploaded: RemoteFile,
        pushed: SyncSnapshot,
    ): Boolean = try {
        reconcileAfterPushOrThrow(provider, token, account, uploaded, pushed)
    } catch (error: SyncException) {
        fail("已上传，但读取云端最新版本失败：${error.message}")
        scheduleAutoSync()
        false
    } catch (error: Exception) {
        val message = error.message ?: "请稍后重试"
        fail("已上传，但校验云端最新版本失败：$message")
        scheduleAutoSync()
        false
    }

    private suspend fun reconcileAfterPushOrThrow(
        provider: PlaylistSyncProvider,
        token: String,
        account: SyncAccountEntity,
        uploaded: RemoteFile,
        pushed: SyncSnapshot,
    ): Boolean {
        var base = pushed
        var lastUploaded = uploaded
        var round = 0
        while (true) {
            if (round++ >= MAX_PUSH_ROUNDS) {
                fail("云端文件在同步期间持续变化，请稍后再试。")
                return false
            }
            val latest = provider.read(token, account.remoteId)
            // 内容就是我们刚推上去的那一版，只是 revision 又变了：已经收敛，不是别的设备插进来
            if (remoteMatches(latest, lastUploaded) || holdsSnapshot(latest, base)) {
                saveBase(base, latest.revision)
                saveAccount(account.copy(
                    lastSyncedAt = System.currentTimeMillis(),
                    remoteRevision = latest.revision,
                    remoteUrl = latest.htmlUrl,
                ))
                return true
            }
            val remote = SyncJson.decode(latest.content)
            val local = localSnapshot()
            val result = SyncMerge.merge(base, local, remote)
            if (result.conflicts.isNotEmpty()) {
                recordConflicts(result.conflicts)
                if (result.playlists.isNotEmpty() || result.favorites.isNotEmpty() || result.cookies.isNotEmpty()) {
                    applySnapshot(
                        SyncSnapshot(
                            deviceId = deviceId,
                            playlists = result.playlists,
                            favorites = result.favorites,
                            cookies = result.cookies,
                            lxSources = result.lxSources,
                            sodaIdentity = result.sodaIdentity,
                        neteaseIdentity = result.neteaseIdentity,
                        ),
                        removeAbsent = false,
                        dirty = true,
                    )
                }
                saveAccount(account.copy(remoteRevision = latest.revision, remoteUrl = latest.htmlUrl))
                _state.update {
                    it.copy(
                        status = SyncStatus.NeedsAttention,
                        phase = "",
                        message = "有 ${result.conflicts.size} 个歌单需要处理冲突，处理前不会上传。",
                        error = "",
                    )
                }
                return false
            }
            if (snapshotSignature(local) == snapshotSignature(remote)) {
                saveBase(remote, latest.revision)
                saveAccount(account.copy(
                    lastSyncedAt = System.currentTimeMillis(),
                    remoteRevision = latest.revision,
                    remoteUrl = latest.htmlUrl,
                ))
                return true
            }
            val merged = SyncSnapshot(
                deviceId = deviceId,
                updatedAt = SyncTime.nowIso(),
                playlists = result.playlists,
                favorites = result.favorites,
                cookies = result.cookies,
                lxSources = result.lxSources,
                sodaIdentity = result.sodaIdentity,
                neteaseIdentity = result.neteaseIdentity,
            )
            // 上传前再确认一次；若又变了，回到循环开头按最新内容重新合并
            val check = provider.read(token, account.remoteId)
            if (!sameRemoteState(check, latest)) continue
            _state.update { it.copy(phase = "正在同步其他设备的更新") }
            applySnapshot(merged, removeAbsent = false, dirty = true)
            lastUploaded = try {
                upload(provider, token, account, merged, check)
            } catch (error: SyncException) {
                // 又被别的设备抢先写了：回到开头按最新内容再合并一次
                if (error.kind != SyncFailureKind.Precondition) throw error
                continue
            }
            base = merged
        }
    }

    private suspend fun recordConflicts(conflicts: List<MergeConflict>) {
        db.withTransaction {
            syncDao.clearConflicts()
            conflicts.forEach { conflict ->
                syncDao.putConflict(
                    SyncConflictEntity(
                        playlistId = conflict.playlistId,
                        localSnapshot = SyncJson.encodePlaylist(conflict.local),
                        remoteSnapshot = SyncJson.encodePlaylist(conflict.remote),
                        baseSnapshot = SyncJson.encodePlaylist(conflict.base),
                        detectedAt = System.currentTimeMillis(),
                    )
                )
            }
        }
    }

    private suspend fun upload(
        provider: PlaylistSyncProvider,
        token: String,
        account: SyncAccountEntity,
        snapshot: SyncSnapshot,
        remoteFile: RemoteFile,
    ): RemoteFile {
        val content = encodeForUpload(snapshot, account.provider)
        val uploaded = if (account.remoteId.isBlank()) {
            provider.create(token, content)
        } else {
            provider.update(
                token,
                if (remoteFile.id.isBlank()) account.remoteId else remoteFile.id,
                content,
                remoteFile.revision,
            )
        }
        markClean(snapshot)
        return uploaded
    }

    private suspend fun markClean(snapshot: SyncSnapshot) {
        val uploaded = snapshot.playlists.associateBy { it.id }
        libraryDao.allPlaylistsOnce().forEach { playlist ->
            val remote = uploaded[playlist.id] ?: return@forEach
            if (playlist.dirty && playlist.updatedAt == SyncTime.toMillis(remote.updatedAt)) {
                libraryDao.markClean(playlist.id, playlist.updatedAt, dirty = false)
            }
        }
    }

    private suspend fun saveAccount(account: SyncAccountEntity) {
        syncDao.putAccount(account.copy(updatedAt = System.currentTimeMillis()))
    }

    /**
     * 读同步基线。基线是整份同步文件 JSON，歌单多时可达数 MB；直接 `SELECT *`
     * 会让 SQLite 把整行塞进 CursorWindow，超过约 2 MB 就抛
     * “Row too big to fit into CursorWindow”，同步会一直失败。
     * 这里先取字符长度，再按字符分块取回拼接，单块远小于窗口上限。
     * 返回 null 表示没有基线（首次同步）；空串表示基线为空。
     */
    private suspend fun readBaseSnapshot(accountId: String): String? {
        val total = syncDao.baseSnapshotLength(accountId) ?: return null
        return readChunkedText(total, BASE_SNAPSHOT_CHUNK_CHARS) { offset, size ->
            syncDao.baseSnapshotChunk(accountId, offset, size)
        }
    }

    private suspend fun saveBase(snapshot: SyncSnapshot, revision: String) {
        val account = syncDao.accountOnce() ?: return
        syncDao.putBase(
            SyncBaseEntity(
                accountId = account.provider,
                snapshot = SyncJson.encode(snapshot),
                remoteRevision = revision,
                updatedAt = System.currentTimeMillis(),
            )
        )
    }

    private suspend fun pruneTombstones() {
        libraryDao.pruneDeleted(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000)
    }

    private fun finish(message: String) {
        _state.update {
            it.copy(
                status = if (it.conflicts.isEmpty()) SyncStatus.Idle else SyncStatus.NeedsAttention,
                phase = "",
                message = message,
                error = "",
                initialMerge = null,
            )
        }
    }

    private fun fail(message: String) {
        _state.update {
            it.copy(
                status = SyncStatus.Error,
                phase = "",
                error = message,
                message = "",
            )
        }
    }

    private fun emit(message: String, error: Boolean = false) {
        _events.tryEmit(SyncEvent(message, error))
    }

    private fun toConflictUi(conflict: SyncConflictEntity): SyncConflictUi {
        val local = SyncJson.decodePlaylist(conflict.localSnapshot)
        val remote = SyncJson.decodePlaylist(conflict.remoteSnapshot)
        return SyncConflictUi(
            playlistId = conflict.playlistId,
            name = local?.name ?: remote?.name ?: "未命名歌单",
            localTracks = local?.tracks?.size ?: 0,
            remoteTracks = remote?.tracks?.size ?: 0,
            localUpdatedAt = SyncTime.toMillis(local?.updatedAt).takeIf { it > 0 } ?: conflict.detectedAt,
            remoteUpdatedAt = SyncTime.toMillis(remote?.updatedAt).takeIf { it > 0 } ?: conflict.detectedAt,
            localDeleted = local?.deletedAt != null,
            remoteDeleted = remote?.deletedAt != null,
        )
    }

    companion object {
        const val WORK_NAME = "mymusic-library-sync"
        const val LOCAL_CHANGE_DEBOUNCE_MS = 1_000L
        const val SCREEN_PULL_STALE_MS = 30_000L
        private const val MAX_PUSH_ROUNDS = 3
        // 分块读基线的字符数：中文按 UTF-8 约 3 字节/字，256K 字符仍远低于 2 MB 的 CursorWindow 上限
        private const val BASE_SNAPSHOT_CHUNK_CHARS = 256 * 1024
    }
}

/**
 * 把超过 CursorWindow 单行上限的大文本按字符分块读全，用于同步基线这类整份 JSON。
 *
 * [length] 是 SQLite `length()` 的结果，[read] 的 offset/size 是 SQLite `substr()` 的参数，
 * 两边数的都是 **Unicode 码位**；而 Kotlin `String.length` 数的是 **UTF-16 码元**。
 * 一个非 BMP 字符（emoji、CJK 扩展区等）在 SQLite 里算 1 个字符、在 Kotlin 里算 2 个，
 * 所以推进 offset 必须按码位算——用 `chunk.length` 每跨一次块边界就会多跳 1 个字符，
 * 静默丢字，拼回来的 JSON 解析失败后会一路掉进「首次同步」分支。
 */
internal suspend fun readChunkedText(
    length: Int,
    chunkChars: Int,
    read: suspend (offset: Int, size: Int) -> String?,
): String? {
    if (length <= 0) return ""
    val out = StringBuilder(length)
    var offset = 1 // SQLite substr 的下标从 1 开始
    while (offset <= length) {
        val chunk = read(offset, chunkChars) ?: return null
        if (chunk.isEmpty()) break
        out.append(chunk)
        offset += chunk.codePointCount(0, chunk.length)
    }
    return out.toString()
}

/** 进入页面时是否值得拉取：比前台 15 分钟阈值短得多，但避免页面切换连续请求。 */
internal fun shouldPullOnScreen(lastSyncedAt: Long, now: Long): Boolean =
    now - lastSyncedAt >= SyncCoordinator.SCREEN_PULL_STALE_MS

/** revision 是首选依据；服务端没给 revision 时退回比较时间戳和内容。 */
internal fun remoteMatches(current: RemoteFile, other: RemoteFile): Boolean {
    if (current.revision.isNotBlank() && other.revision.isNotBlank()) return current.revision == other.revision
    return current.updatedAt == other.updatedAt && current.content == other.content
}

/**
 * 两次云端读结果是不是同一份内容。[remoteMatches] 之外再认一条：解出来的快照签名一致。
 * Gitee 的 revision 只是 `updated_at`（秒级），推送后立刻再读经常对得上内容、对不上时间戳，
 * 只比 revision 会把“没人动过”当成“云端被改了”，白合并几轮还把轮次用光。
 */
internal fun sameRemoteState(current: RemoteFile, other: RemoteFile): Boolean {
    if (remoteMatches(current, other)) return true
    val a = runCatching { SyncJson.decode(current.content) }.getOrNull() ?: return false
    val b = runCatching { SyncJson.decode(other.content) }.getOrNull() ?: return false
    return snapshotSignature(a) == snapshotSignature(b)
}

/**
 * 云端现在放着的是不是正好就是我们刚写出去的那一版。是的话这台设备已经收敛，
 * 不管 revision 因为什么原因变了（Gitee 的秒级时间戳、服务端延迟刷新）都该算同步成功，
 * 不能再当成别的设备插进来、重新合并重新推一遍——那样每推一次 revision 就又变一次，
 * 几轮之后只会得到“云端文件在同步期间持续变化”。
 */
internal fun holdsSnapshot(file: RemoteFile, snapshot: SyncSnapshot): Boolean =
    runCatching { snapshotSignature(SyncJson.decode(file.content)) == snapshotSignature(snapshot) }
        .getOrDefault(false)
