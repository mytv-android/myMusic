package com.github.mytv.music.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.StrictMode
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import com.github.mytv.music.ForegroundActivity
import com.github.mytv.music.data.GithubMirror
import com.github.mytv.music.data.GithubMirrors
import com.github.mytv.music.data.MirrorRoute
import com.github.mytv.music.data.NetworkIo
import com.github.mytv.music.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

@Serializable
data class UpdateManifest(
    val schema: String = "",
    val channel: String = "stable",
    val versionCode: Long = 0,
    val versionName: String = "",
    val tag: String = "",
    val publishedAt: String = "",
    val minSdk: Int = 0,
    val apk: UpdateApk = UpdateApk(),
    val packages: Map<String, Map<String, UpdateApk>> = emptyMap(),
    val notes: List<String> = emptyList(),
)

@Serializable
data class UpdateApk(
    val url: String = "",
    @SerialName("size") val size: Long = 0,
    @SerialName("sha256") val sha256: String = "",
) {
    internal fun hasValidSha256(): Boolean =
        sha256.length == 64 && sha256.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
}

/** 包名与 ABI 只用于优先选择；没有匹配项时回退，由系统安装器决定能否安装。 */
internal fun UpdateManifest.selectApk(packageName: String, supportedAbis: List<String>): UpdateApk? {
    val variants = packages[packageName]?.takeIf { it.isNotEmpty() }
        ?: packages.values.firstOrNull { it.isNotEmpty() }
    if (variants != null) {
        supportedAbis.firstNotNullOfOrNull { variants[it] }?.let { return it }
        variants["universal"]?.let { return it }
        variants.values.firstOrNull()?.let { return it }
    }
    return apk.takeIf { it.url.isNotBlank() }
}

data class UpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val tag: String,
    val publishedAt: String,
    val size: Long,
    val url: String,
    val sha256: String,
    val notes: List<String>,
)

enum class UpdatePhase { Idle, Checking, Available, Downloading, Verifying, Ready, WaitingInstaller, Error }

data class UpdateUiState(
    val currentVersionName: String = "",
    val currentVersionCode: Long = 0,
    val phase: UpdatePhase = UpdatePhase.Idle,
    val info: UpdateInfo? = null,
    val progress: Float = 0f,
    val phaseLabel: String = "",
    val message: String = "",
    val error: String = "",
    val file: File? = null,
    val permissionRequired: Boolean = false,
    val silentInstallExpected: Boolean = false,
)

enum class InstallResult { Launched, NeedsPermission, Failed }

class UpdateRepository(
    private val context: Context,
    private val settings: SettingsStore,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        // 读超时与速度门槛取同一个值：超过 5 秒一个字节都读不到，这条线路对这次请求
        // 就已经没用了，赶紧失败换下一站，而不是干等 60 秒。
        .readTimeout(GithubMirrors.SPEED_GATE_MS, TimeUnit.MILLISECONDS)
        .build(),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    @Volatile
    private var activeCall: okhttp3.Call? = null

    /** 检查更新与下载各自缓存一份线路测速结果，避免每次请求都重新探测。 */
    private var manifestProbeExpiry = 0L
    private var manifestProbeOrder: List<MirrorRoute>? = null
    /** 测速结果对应的镜像设置；用户换了线路，旧顺序立刻作废。 */
    private var manifestProbeMirror: GithubMirror? = null
    private var downloadProbeExpiry = 0L
    private var downloadProbeOrder: List<MirrorRoute>? = null
    private var downloadProbeMirror: GithubMirror? = null

    @Volatile
    private var downloadCancelled = false

    /** 这次安装是否已经改用过 ROM 自带的系统安装器兜底；每开始一次新安装重置。 */
    @Volatile
    private var installFallbackTried = false

    /** 安装会话失败时不在前台，先记下来，回到应用再拉起系统安装器（后台 startActivity 会被系统拦掉）。 */
    @Volatile
    private var installFallbackPending = false

    init {
        val info = currentPackageInfo()
        _state.value = UpdateUiState(
            currentVersionName = info?.name.orEmpty(),
            currentVersionCode = info?.code ?: 0L,
            silentInstallExpected = UpdateInstallPolicy.silentInstallExpected(context),
        )
    }

    private data class CurrentVersion(val name: String, val code: Long)

    private fun currentPackageInfo(): CurrentVersion? = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        CurrentVersion(info.versionName.orEmpty(), code)
    }.getOrNull()

    suspend fun check(manual: Boolean): Boolean = withContext(Dispatchers.IO) {
        _state.update { it.copy(phase = UpdatePhase.Checking, phaseLabel = "正在检查更新", error = "", permissionRequired = false) }
        try {
            // 远程清单可能已经过期，顺手补一次；拉不到也不影响内置清单。
            GithubMirrors.refreshListIfStale(context)
            val manifest = fetchManifest(manifestMirrorOrder())
                ?: throw IOException("检查更新失败：所有线路均不可用")
            settings.lastUpdateCheck(System.currentTimeMillis())
            val current = currentPackageInfo() ?: throw IOException("无法读取当前版本")
            if (manifest.versionCode <= current.code) {
                _state.update {
                    it.copy(
                        currentVersionName = current.name,
                        currentVersionCode = current.code,
                        phase = UpdatePhase.Idle,
                        info = null,
                        message = "已是最新版本",
                        error = "",
                        phaseLabel = "",
                    )
                }
                return@withContext true
            }
            val updateApk = manifest.selectApk(context.packageName, Build.SUPPORTED_ABIS.toList())
                ?: throw IOException("更新清单缺少安装包")
            if (updateApk.url.isBlank() || updateApk.size <= 0L || !updateApk.hasValidSha256()) {
                throw IOException("更新清单缺少安装包地址、大小或合法的 SHA-256")
            }
            val info = UpdateInfo(
                versionCode = manifest.versionCode,
                versionName = manifest.versionName,
                tag = manifest.tag,
                publishedAt = manifest.publishedAt,
                size = updateApk.size,
                url = updateApk.url,
                sha256 = updateApk.sha256,
                notes = manifest.notes,
            )
            _state.update {
                it.copy(
                    currentVersionName = current.name,
                    currentVersionCode = current.code,
                    phase = UpdatePhase.Available,
                    info = info,
                    message = if (manual) "发现新版本 ${info.versionName}（构建 ${info.versionCode}）" else "",
                    error = "",
                    phaseLabel = "",
                )
            }
            true
        } catch (error: Exception) {
            _state.update {
                it.copy(
                    phase = if (manual) UpdatePhase.Error else UpdatePhase.Idle,
                    phaseLabel = "",
                    error = if (manual) error.message ?: "检查更新失败" else "",
                    message = if (manual) "" else it.message,
                )
            }
            false
        }
    }

    suspend fun download(): Boolean = withContext(Dispatchers.IO) {
        val info = _state.value.info ?: return@withContext false
        val current = _state.value.phase
        if (current == UpdatePhase.Downloading || current == UpdatePhase.Verifying) return@withContext false
        val directory = File(context.filesDir, "updates").apply { mkdirs() }
        val safeVersion = info.versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(directory, "myMusic-$safeVersion.apk")
        if (info.size > 0 && directory.usableSpace < info.size + 8L * 1024 * 1024) {
            _state.update {
                it.copy(
                    phase = UpdatePhase.Error,
                    error = "存储空间不足，至少需要 ${formatSize(info.size)} 可用空间",
                    file = null,
                )
            }
            return@withContext false
        }
        _state.update {
            it.copy(
                phase = UpdatePhase.Downloading,
                progress = 0f,
                phaseLabel = "正在下载",
                error = "",
                file = null,
                permissionRequired = false,
            )
        }
        downloadCancelled = false
        try {
            var lastError: Exception? = null
            var downloaded = false
            for (route in downloadMirrorOrder(info.url)) {
                if (downloadCancelled) break
                _state.update { it.copy(progress = 0f) }
                try {
                    val url = route.urlFor(info.url) ?: throw IOException("不支持此下载地址")
                    downloadFrom(url, target, info)
                    downloaded = true
                    break
                } catch (error: Exception) {
                    activeCall = null
                    target.delete()
                    Log.w(TAG, "更新包下载失败（${route.label}）", error)
                    lastError = IOException("线路 ${route.label}：${error.message ?: "下载失败"}", error)
                }
            }
            if (!downloaded) throw lastError ?: IOException("下载已取消")
            _state.update { it.copy(phase = UpdatePhase.Verifying, phaseLabel = "正在校验 SHA-256", progress = 1f) }
            verifyApk(target, info)
            installFallbackTried = false
            installFallbackPending = false
            _state.update {
                it.copy(
                    phase = UpdatePhase.Ready,
                    phaseLabel = "校验通过",
                    progress = 1f,
                    file = target,
                    error = "",
                    message = "更新包校验通过，正在打开系统安装器",
                )
            }
            true
        } catch (error: Exception) {
            activeCall = null
            target.delete()
            _state.update {
                it.copy(
                    phase = UpdatePhase.Error,
                    phaseLabel = "",
                    error = error.message ?: "更新包下载失败",
                    file = null,
                )
            }
            false
        }
    }

    /** 应用退出时终止仍在进行的下载，避免后台线程继续写缓存。 */
    fun cancelDownload() {
        downloadCancelled = true
        activeCall?.let { NetworkIo.cancel(it) }
        activeCall = null
    }

    /** 从单个线路下载更新包；大小或摘要对不上会抛异常，由调用方换下一条线路。 */
    private fun downloadFrom(url: String, target: File, info: UpdateInfo) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        val call = http.newCall(request)
        activeCall = call
        call.execute().use { response ->
            if (!response.isSuccessful) throw IOException("下载失败（HTTP ${response.code}）")
            val body = response.body
            val total = info.size.takeIf { it > 0 } ?: body.contentLength()
            val digest = MessageDigest.getInstance("SHA-256")
            var copied = 0L
            val progressGate = DownloadProgressGate()
            // 速度门槛：小于门槛的小文件要求 5 秒内下完，大文件要求 5 秒内过门槛。
            val gateBytes = minOf(
                GithubMirrors.SPEED_GATE_MIN_BYTES,
                if (total > 0) total else GithubMirrors.SPEED_GATE_MIN_BYTES,
            )
            val gateDeadline = System.currentTimeMillis() + GithubMirrors.SPEED_GATE_MS
            val buffer = ByteArray(64 * 1024)
            target.outputStream().use { output ->
                body.byteStream().use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        copied += read
                        if (total > 0 && progressGate.shouldEmit(System.nanoTime(), complete = copied >= total)) {
                            _state.update { it.copy(progress = (copied.toFloat() / total).coerceIn(0f, 1f)) }
                        }
                        if (copied < gateBytes && System.currentTimeMillis() > gateDeadline) {
                            throw IOException(
                                "前 ${GithubMirrors.SPEED_GATE_MS / 1000} 秒只下载了 " +
                                    "${copied / 1024} KB，低于速度门槛",
                            )
                        }
                    }
                }
            }
            if (info.size > 0 && copied != info.size) {
                throw IOException("下载大小与更新清单不一致")
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actual.equals(info.sha256, ignoreCase = true)) {
                throw IOException("更新包 SHA-256 校验失败")
            }
        }
        activeCall = null
    }

    /**
     * GitHub 直连在国内经常超时，内置多个加速镜像 + 源站直连兜底。
     * 并发测速后按耗时升序使用，测速结果缓存 5 分钟；不可达的线路留在末尾作为兜底。
     *
     * 线路顺序见 [GithubMirrors]：内置一份，运行时再与 gitee `my-mirror` 的最新清单合并，
     * 铁律是「镜像 / 国内直连优先，raw 最后兜底」。
     */
    private suspend fun probeMirrors(target: String, routes: List<MirrorRoute>): List<MirrorRoute> = coroutineScope {
        val results = routes.map { route ->
            async {
                val url = route.urlFor(target)
                val startedAt = System.nanoTime()
                val reachable = if (url == null) {
                    false
                } else withTimeoutOrNull(PROBE_TIMEOUT_MS) {
                    try {
                        val request = Request.Builder()
                            .url(url)
                            .head()
                            .header("User-Agent", USER_AGENT)
                            .build()
                        http.newCall(request).execute().use { it.isSuccessful || it.code == 405 }
                    } catch (_: Exception) {
                        false
                    }
                }
                route to if (reachable == true) System.nanoTime() - startedAt else Long.MAX_VALUE
            }
        }.awaitAll()
        results.sortedWith(compareBy({ it.second }, { it.first.label })).map { it.first }
    }

    private suspend fun manifestMirrorOrder(): List<MirrorRoute> {
        val now = System.currentTimeMillis()
        val selected = settings.state.first().githubMirror
        manifestProbeOrder
            ?.takeIf { now < manifestProbeExpiry && manifestProbeMirror == selected }
            ?.let { return it }
        return probeMirrors(MANIFEST_URL, GithubMirrors.candidates(context, MANIFEST_URL, selected)).let { order ->
            manifestProbeOrder = order
            manifestProbeMirror = selected
            manifestProbeExpiry = now + PROBE_TTL_MS
            order
        }
    }

    private suspend fun downloadMirrorOrder(target: String): List<MirrorRoute> {
        val now = System.currentTimeMillis()
        val selected = settings.state.first().githubMirror
        downloadProbeOrder
            ?.takeIf { now < downloadProbeExpiry && downloadProbeMirror == selected }
            ?.let { return it }
        return probeMirrors(target, GithubMirrors.candidates(context, target, selected)).let { order ->
            downloadProbeOrder = order
            downloadProbeMirror = selected
            downloadProbeExpiry = now + PROBE_TTL_MS
            order
        }
    }

    /** 依次尝试各线路，返回第一个能解析且 schema 正确的更新清单。 */
    private fun fetchManifest(order: List<MirrorRoute>): UpdateManifest? {
        for (route in order) {
            val url = route.urlFor(MANIFEST_URL) ?: continue
            val body = fetchText(url) ?: continue
            val manifest = runCatching { json.decodeFromString<UpdateManifest>(body) }.getOrNull() ?: continue
            if (manifest.schema == "mymusic.update") return manifest
        }
        return null
    }

    private fun fetchText(url: String): String? = try {
        val request = Request.Builder()
            .url(url)
            .header("Cache-Control", "no-cache")
            .header("User-Agent", USER_AGENT)
            .build()
        http.newCall(request).execute().use { response ->
            if (response.isSuccessful) response.body.string() else null
        }
    } catch (_: Exception) {
        null
    }

    private fun verifyApk(file: File, info: UpdateInfo) {
        if (!file.isFile || file.length() <= 0L) throw IOException("更新包不存在或为空")
        if (file.length() != info.size) {
            throw IOException("更新包大小与发布清单不一致，已拒绝安装")
        }
        val actualSha256 = file.inputStream().use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
            digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }
        if (!actualSha256.equals(info.sha256, ignoreCase = true)) {
            throw IOException("更新包 SHA-256 校验失败，已拒绝安装")
        }

        val archive = runCatching {
            context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
        }.getOrNull() ?: return
        val archiveApplication = archive.applicationInfo ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            archiveApplication.minSdkVersion > Build.VERSION.SDK_INT
        ) {
            throw IOException("更新包需要 Android ${archiveApplication.minSdkVersion} 或更高版本")
        }
    }

    fun canInstallPackages(): Boolean = UpdateInstallPolicy.canInstallPackages(context)

    /** 提交前重新校验，避免缓存被替换或进程重启后把未验证的字节交给系统。 */
    suspend fun install(file: File): InstallResult {
        _state.update { it.copy(permissionRequired = false, error = "") }
        // 每次新安装都有一次换系统安装器兜底的机会；用户点重试也一样。
        installFallbackTried = false
        installFallbackPending = false
        if (!canInstallPackages()) {
            _state.update {
                it.copy(
                    phase = UpdatePhase.Ready,
                    phaseLabel = "等待安装权限",
                    permissionRequired = true,
                    message = "请先允许 myMusic 安装未知来源应用",
                )
            }
            return InstallResult.NeedsPermission
        }
        val info = _state.value.info
        if (info == null) {
            _state.update { it.copy(phase = UpdatePhase.Error, error = "更新信息已失效，请重新检查更新", file = null) }
            return InstallResult.Failed
        }
        try {
            withContext(Dispatchers.IO) { verifyApk(file, info) }
        } catch (error: Exception) {
            file.delete()
            _state.update {
                it.copy(
                    phase = UpdatePhase.Error,
                    phaseLabel = "",
                    error = error.message ?: "更新包校验失败",
                    file = null,
                    permissionRequired = false,
                )
            }
            return InstallResult.Failed
        }
        if (UpdateInstallPolicy.preferSystemInstallerBeforeSession(Build.VERSION.SDK_INT) &&
            ForegroundActivity.get() != null &&
            runCatching { handOffToSystemInstaller(file) }.getOrDefault(false)
        ) {
            InstallStatusReceiver.cancelNotification(context)
            withContext(Dispatchers.IO) { deleteExportedCopy(file) }
            _state.update {
                it.copy(
                    phase = UpdatePhase.WaitingInstaller,
                    phaseLabel = "等待系统安装",
                    progress = 1f,
                    permissionRequired = false,
                    error = "",
                    message = "已交给系统安装器，请按提示继续",
                )
            }
            return InstallResult.Launched
        }
        return try {
            withContext(Dispatchers.IO) {
                deleteExportedCopy(file)
                commitInstallSession(file)
            }
            _state.update {
                it.copy(
                    phase = UpdatePhase.Ready,
                    phaseLabel = "正在安装",
                    progress = 1f,
                    permissionRequired = false,
                    error = "",
                    message = if (it.silentInstallExpected) {
                        "正在通过系统安装更新；若系统仍要求确认，请点击继续"
                    } else {
                        "正在通过系统安装更新；系统会弹出安装确认，请点击继续"
                    },
                )
            }
            InstallResult.Launched
        } catch (error: Exception) {
            Log.w(TAG, "PackageInstaller 会话安装失败", error)
            val needsPermission = !canInstallPackages()
            val detail = error.message?.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()
            _state.update {
                it.copy(
                    phase = UpdatePhase.Error,
                    phaseLabel = "",
                    error = "无法创建系统安装会话$detail",
                    permissionRequired = needsPermission,
                )
            }
            if (needsPermission) InstallResult.NeedsPermission else InstallResult.Failed
        }
    }

    /**
     * 走系统 PackageInstaller 会话安装。APK 字节直接写入私有 session，不经过 FileProvider，
     * 也不依赖 ROM 是否注册 ACTION_VIEW / ACTION_INSTALL_PACKAGE。
     */
    private fun commitInstallSession(file: File) {
        val installer = context.packageManager.packageInstaller
        // 上次等待确认时进程被杀，session 仍归系统所有；开新安装前先清掉遗留会话。
        installer.mySessions.forEach { session ->
            runCatching { installer.abandonSession(session.sessionId) }
                .onFailure { Log.w(TAG, "清理遗留安装会话失败", it) }
        }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                setInstallReason(PackageManager.INSTALL_REASON_USER)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // 只是请求；不是 installer of record 或 OEM 强制确认时仍会回调 PENDING_USER_ACTION。
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
            }
        }
        var sessionId = -1
        var committed = false
        try {
            sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                file.inputStream().use { input ->
                    session.openWrite("base.apk", 0, file.length()).use { output ->
                        input.copyTo(output, 64 * 1024)
                        output.flush()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) session.fsync(output)
                    }
                }
                session.commit(InstallStatusReceiver.resultPendingIntent(context, sessionId).intentSender)
                committed = true
            }
        } catch (error: Exception) {
            // commit 成功后 session 归系统所有，即使 close 失败也不能再 abandon。
            if (sessionId >= 0 && !committed) runCatching { installer.abandonSession(sessionId) }
            throw error
        }
    }

    /** 静态接收器把 PackageInstaller 的结果交回同一个 StateFlow。 */
    fun onInstallStatus(status: Int, message: String) {
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> _state.update {
                it.copy(
                    phase = UpdatePhase.Ready,
                    phaseLabel = "等待系统确认",
                    permissionRequired = false,
                    error = "",
                    message = "系统需要你确认本次安装，请点击继续",
                )
            }
            PackageInstaller.STATUS_SUCCESS -> _state.update {
                it.copy(
                    phase = UpdatePhase.Ready,
                    phaseLabel = "安装完成",
                    permissionRequired = false,
                    error = "",
                    message = "更新包已安装，应用即将重启",
                )
            }
            else -> {
                val permissionMissing =
                    status == PackageInstaller.STATUS_FAILURE_BLOCKED && !canInstallPackages()
                _state.update {
                    it.copy(
                        phase = UpdatePhase.Error,
                        phaseLabel = "",
                        error = UpdateInstallPolicy.describeStatus(status, message),
                        permissionRequired = permissionMissing,
                        message = "",
                    )
                }
                // 会话被取消/拒绝时别停在“安装已取消”上等用户再点一次，直接换系统安装器兜底。
                if (!permissionMissing && _state.value.file != null &&
                    UpdateInstallPolicy.worthSystemInstallerFallback(status)
                ) {
                    fallbackToSystemInstaller()
                }
            }
        }
    }

    /**
     * PackageInstaller 会话没装成、或系统确认界面无法拉起时改用 ROM 自带的系统安装器。
     * 先进入等待安装阶段并清掉旧通知，再依次尝试 content:// 与 file://；两种 URI 都失败时
     * 保留私有目录里的待安装 APK，只提示用户稍后重试。
     *
     * @return 是否已接手本次安装（含排队到前台再拉起或已展示失败提示）。
     */
    fun fallbackToSystemInstaller(): Boolean {
        if (installFallbackTried) {
            installFallbackPending = false
            return false
        }
        val file = _state.value.file ?: run {
            installFallbackPending = false
            return false
        }
        installFallbackPending = false
        InstallStatusReceiver.cancelNotification(context)
        _state.update {
            it.copy(
                phase = UpdatePhase.WaitingInstaller,
                phaseLabel = "等待系统安装",
                permissionRequired = false,
                error = "",
                message = "正在打开系统安装器",
            )
        }
        if (ForegroundActivity.get() == null) {
            installFallbackPending = true
            return true
        }
        installFallbackTried = true
        deleteExportedCopy(file)
        if (handOffToSystemInstaller(file)) {
            _state.update {
                it.copy(
                    phase = UpdatePhase.WaitingInstaller,
                    phaseLabel = "等待系统安装",
                    permissionRequired = false,
                    error = "",
                    message = "系统安装没有完成，已改用系统安装器打开更新包，请按提示继续",
                )
            }
            return true
        }
        _state.update {
            it.copy(
                phase = UpdatePhase.Error,
                phaseLabel = "",
                permissionRequired = false,
                error = SYSTEM_INSTALLER_UNAVAILABLE,
                message = "",
            )
        }
        Toast.makeText(context, SYSTEM_INSTALLER_UNAVAILABLE, Toast.LENGTH_LONG).show()
        return true
    }

    /** 安装会话失败时应用不在前台（系统安装器盖在前面）；回到应用后补一次兜底安装。返回是否接手了这次失败。 */
    fun resumeFallbackIfPending(): Boolean {
        if (!installFallbackPending) return false
        fallbackToSystemInstaller()
        return true
    }

    /**
     * 打开“安装未知应用”授权页。各 ROM 的设置页面不一样，按带包名的专用页 → 不带包名的同名页
     * → 安全设置页 → 应用详情页逐级退，全部没有时直接把更新包交给系统安装器。
     */
    suspend fun openInstallPermissionSettings(): Boolean {
        for (intent in installPermissionIntents()) {
            if (tryStartActivity(intent)) return true
        }
        fallbackToSystemInstaller()
        return false
    }

    private fun installPermissionIntents(): List<Intent> {
        val packageUri = Uri.parse("package:${context.packageName}")
        fun setting(action: String, data: Uri?) = Intent(action, data).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val intents = mutableListOf<Intent>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            intents += setting(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri)
            intents += setting(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, null)
        }
        // 电视 ROM 常常没有按应用授权页，只有这一页上的全球「未知来源」开关
        intents += setting(android.provider.Settings.ACTION_SECURITY_SETTINGS, null)
        intents += setting(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
        return intents
    }

    private fun tryStartActivity(intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (error: Exception) {
        Log.w(TAG, "打开 ${intent.action} 失败", error)
        false
    }

    /**
     * 把已下载的更新包以 content:// 交给 ROM 自己的安装器界面。有的电视 ROM 不注册「安装未知应用」
     * 授权页，但 APK 安装界面是有的（应用市场都靠它装应用）；安装以安装器自己的身份进行，
     * 不受本应用 appop 的限制。content:// 拉不起来时再按旧 ROM 的兼容方式尝试 file://。
     */
    @Suppress("DEPRECATION")
    private fun handOffToSystemInstaller(file: File): Boolean {
        val contentUri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()
        if (contentUri != null && launchSystemInstaller(contentUri, grantRead = true)) return true

        // 少数电视 ROM 不认 content://，但还能接受旧式 file://；先关闭 VM 的 file URI 暴露检查。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().build())
        }
        return launchSystemInstaller(Uri.fromFile(file), grantRead = false)
    }

    @Suppress("DEPRECATION")
    private fun launchSystemInstaller(uri: Uri, grantRead: Boolean): Boolean {
        val intents = listOf(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK_MIME),
            Intent(Intent.ACTION_INSTALL_PACKAGE).setDataAndType(uri, APK_MIME),
        )
        for (intent in intents) {
            var flags = Intent.FLAG_ACTIVITY_NEW_TASK
            if (grantRead) flags = flags or Intent.FLAG_GRANT_READ_URI_PERMISSION
            if (tryStartActivity(intent.addFlags(flags))) return true
        }
        return false
    }

    /** 清掉旧版本曾经导出到外部目录的同名更新包；待安装包始终保留在应用私有目录。 */
    private fun deleteExportedCopy(file: File) {
        val directory = context.getExternalFilesDir(null) ?: return
        val exported = File(directory, file.name)
        if (!exported.exists()) return
        runCatching { exported.delete() }
            .onFailure { Log.w(TAG, "清理旧版本导出的更新包失败", it) }
    }

    fun openReleasePage() {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun clearError() {
        _state.update { it.copy(error = "") }
    }

    /**
     * 收起更新浮层。下载失败时清掉错误并回到 Idle，下一次定期复查会重新检查、重新下载；
     * 安装权限卡片只是收起来，更新包留在私有目录里，下次安装或关于页还能直接用。
     */
    fun dismissUpdate() {
        installFallbackPending = false
        _state.update {
            if (it.phase == UpdatePhase.Error) {
                it.copy(phase = UpdatePhase.Idle, info = null, error = "", permissionRequired = false)
            } else {
                it.copy(permissionRequired = false, error = "")
            }
        }
    }

    companion object {
        private const val TAG = "UpdateRepository"
        const val MANIFEST_URL = "https://github.com/mytv-android/myMusic/releases/latest/download/update.json"
        const val RELEASES_URL = "https://github.com/mytv-android/myMusic/releases"
        private const val USER_AGENT = "myMusic-Android"
        private const val APK_MIME = "application/vnd.android.package-archive"
        private const val SYSTEM_INSTALLER_UNAVAILABLE = "系统安装器无法启动，请稍后重试更新"
        private const val PROBE_TTL_MS = 5 * 60 * 1000L
        private const val PROBE_TIMEOUT_MS = 3_000L

    }
}

fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(java.util.Locale.ROOT, "%.1f GB", bytes / 1024.0 / 1024 / 1024)
    bytes >= 1024L * 1024 -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024)
    bytes >= 1024L -> String.format(java.util.Locale.ROOT, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}

/** 发布时间的本地日期；ISO 字符串解析不了就原样显示。 */
fun formatReleaseDate(value: String, zone: ZoneId): String = runCatching {
    DateTimeFormatter.ISO_LOCAL_DATE.withZone(zone).format(Instant.parse(value))
}.getOrDefault(value)
