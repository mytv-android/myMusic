package com.github.mytv.music.overlay

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.WindowInsets
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.R
import com.github.mytv.music.data.PlaybackIslandMode
import com.github.mytv.music.ui.theme.isTelevision
import com.github.mytv.music.widget.PlaybackSnapshot
import com.github.mytv.music.widget.WidgetHub
import com.github.mytv.music.widget.WidgetLinks
import com.github.mytv.music.widget.WidgetTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 原生岛不可用时的应用层播放岛。复用媒体播放前台状态，不再叠一张前台服务通知；
 * 普通悬浮窗位于状态栏下方，不宣称拥有系统状态栏、锁屏或息屏能力。
 */
class PlaybackIslandService : android.app.Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var mode = PlaybackIslandMode.Off
    private var snapshot: PlaybackSnapshot? = null
    private var rendered: PlaybackIslandContent? = null
    private var coverJob: Job? = null
    private var root: LinearLayout? = null
    private var coverImage: ImageView? = null
    private var titleText: TextView? = null
    private var artistText: TextView? = null
    private var compactPlay: ImageButton? = null
    private var expandedPlay: ImageButton? = null
    private var previousButton: ImageButton? = null
    private var nextButton: ImageButton? = null
    private var controls: View? = null
    private var progress: ProgressBar? = null
    private var controlsVisible = false
    private var collapseAt = Long.MAX_VALUE

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(WindowManager::class.java) ?: run {
            stopSelf()
            return
        }
        windowManager = manager
        scope.launch {
            WidgetHub.playback.collect { value ->
                snapshot = value
                if (value == null) {
                    rendered = null
                    removeOverlay()
                } else {
                    if (root == null && floatingIslandAllowed() && !showOverlay()) {
                        stopSelf()
                        return@collect
                    }
                    renderContent()
                    updateProgress()
                }
            }
        }
        scope.launch {
            while (isActive) {
                if (root != null) {
                    updateProgress()
                    if (controlsVisible && SystemClock.elapsedRealtime() >= collapseAt) hideControls()
                }
                delay(if (snapshot?.playing == true) 1000L else 500L)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        mode = intent?.getStringExtra(EXTRA_MODE).toPlaybackIslandMode()
        if (!floatingIslandAllowed()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (snapshot != null && root == null && !showOverlay()) {
            stopSelf()
            return START_NOT_STICKY
        }
        renderContent()
        updateProgress()
        return START_NOT_STICKY
    }

    private fun floatingIslandAllowed(): Boolean = floatingIslandAllowed(
        mode = mode,
        nativeSupported = PlaybackIslandSupport.detect(this).supported,
        television = isTelevision(),
        hasPermission = hasPermission(this),
    )

    private fun showOverlay(): Boolean {
        if (root != null || snapshot == null) return root != null
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(6), dp(5))
            background = GradientDrawable().apply {
                setColor(BACKGROUND)
                cornerRadius = 28f * density
            }
            elevation = 8f * density
            isClickable = true
        }
        val mainRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, 12f * density)
                }
            }
            background = GradientDrawable().apply {
                setColor(COVER_PLACEHOLDER)
                cornerRadius = 12f * density
            }
            contentDescription = "当前歌曲封面"
        }
        mainRow.addView(cover, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(10) })
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val title = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
        }
        val artist = TextView(this).apply {
            textSize = 12f
            setTextColor(SECONDARY)
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
        }
        labels.addView(title)
        labels.addView(artist)
        mainRow.addView(labels, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        fun button(icon: Int, description: String, action: () -> Unit): ImageButton = ImageButton(this).apply {
            setImageResource(icon)
            setColorFilter(Color.WHITE)
            background = null
            contentDescription = description
            setPadding(dp(7), dp(7), dp(7), dp(7))
            setOnClickListener { action() }
        }
        val compact = button(android.R.drawable.ic_media_play, "播放或暂停") { transport("play") }
        mainRow.addView(compact, LinearLayout.LayoutParams(dp(42), dp(42)))
        panel.addView(mainRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val controlsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        val previous = button(android.R.drawable.ic_media_previous, "上一首") {
            showControls()
            transport("previous")
        }
        val expanded = button(android.R.drawable.ic_media_play, "播放或暂停") {
            showControls()
            transport("play")
        }
        val next = button(android.R.drawable.ic_media_next, "下一首") {
            showControls()
            transport("next")
        }
        val close = button(android.R.drawable.ic_menu_close_clear_cancel, "关闭悬浮播放岛", ::closeFromOverlay)
        listOf(previous, expanded, next, close).forEach { view ->
            controlsRow.addView(view, LinearLayout.LayoutParams(dp(48), dp(44)))
        }
        panel.addView(controlsRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(PROGRESS_TRACK)
        }
        panel.addView(progressBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(3)).apply {
            topMargin = dp(4)
        })
        panel.setOnClickListener {
            if (controlsVisible) {
                hideControls()
                openPlayer()
            } else {
                showControls()
            }
        }

        val type = if (Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        }
        val width = playbackIslandWidth(resources.displayMetrics.widthPixels, density)
        params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = ((resources.displayMetrics.widthPixels - width) / 2).coerceAtLeast(0)
            y = defaultTopMargin()
        }
        root = panel
        coverImage = cover
        titleText = title
        artistText = artist
        compactPlay = compact
        expandedPlay = expanded
        previousButton = previous
        nextButton = next
        controls = controlsRow
        progress = progressBar
        controlsVisible = false
        collapseAt = Long.MAX_VALUE
        return runCatching {
            windowManager.addView(panel, params)
            // 这里只是借 insets 派发当「状态栏可能变了」的信号；高度本身从屏幕级 metrics 读，不从这份 insets 读
            ViewCompat.setOnApplyWindowInsetsListener(panel) { _, insets ->
                panel.post { updateWindowLayout() }
                insets
            }
            ViewCompat.requestApplyInsets(panel)
            rendered = null
            renderContent()
            true
        }.getOrElse {
            clearViewReferences()
            false
        }
    }

    private fun showControls() {
        if (root == null) return
        controlsVisible = true
        collapseAt = SystemClock.elapsedRealtime() + CONTROLS_VISIBLE_MS
        controls?.visibility = View.VISIBLE
        compactPlay?.visibility = View.GONE
        updateDescription()
        root?.post { relayout() }
    }

    private fun hideControls() {
        controlsVisible = false
        collapseAt = Long.MAX_VALUE
        controls?.visibility = View.GONE
        compactPlay?.visibility = View.VISIBLE
        updateDescription()
        root?.post { relayout() }
    }

    private fun renderContent() {
        val value = snapshot?.let(::playbackIslandContent)
        if (value == null || value == rendered) return
        rendered = value
        titleText?.text = value.title
        artistText?.text = value.artist
        val playIcon = if (value.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        compactPlay?.setImageResource(playIcon)
        expandedPlay?.setImageResource(playIcon)
        previousButton?.apply {
            isEnabled = value.hasPrevious
            alpha = if (value.hasPrevious) 1f else DISABLED_ALPHA
        }
        nextButton?.apply {
            isEnabled = value.hasNext
            alpha = if (value.hasNext) 1f else DISABLED_ALPHA
        }
        updateDescription()
        loadCover(value)
    }

    private fun updateDescription() {
        val value = rendered ?: return
        root?.contentDescription = "${value.title}，${value.artist}，" +
            (if (value.playing) "正在播放。" else "已暂停。") +
            (if (controlsVisible) "点按歌曲返回播放页" else "点按展开播放控制")
    }

    private fun updateProgress() {
        val value = snapshot ?: return
        val fraction = playbackIslandProgress(value, SystemClock.elapsedRealtime())
        progress?.apply {
            visibility = if (fraction == null) View.GONE else View.VISIBLE
            if (fraction != null) progress = fraction
        }
    }

    private fun loadCover(value: PlaybackIslandContent) {
        coverJob?.cancel()
        val image = coverImage ?: return
        image.setPadding(0, 0, 0, 0)
        image.clearColorFilter()
        if (value.cover.isBlank()) {
            image.setImageResource(R.drawable.ic_stat_mymusic)
            image.setColorFilter(SECONDARY)
            return
        }
        image.setImageResource(R.drawable.ic_stat_mymusic)
        image.setColorFilter(SECONDARY)
        coverJob = scope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                val request = ImageRequest.Builder(this@PlaybackIslandService)
                    .data(value.cover)
                    .size(COVER_REQUEST_PX)
                    .allowHardware(false)
                    .build()
                val result = runCatching { SingletonImageLoader.get(this@PlaybackIslandService).execute(request) }
                    .getOrNull() as? SuccessResult
                runCatching { result?.image?.toBitmap() }.getOrNull()
            }
            if (bitmap != null && rendered?.songKey == value.songKey && rendered?.cover == value.cover) {
                coverImage?.apply {
                    setImageBitmap(bitmap)
                    clearColorFilter()
                }
            }
        }
    }

    private fun transport(action: String) {
        val app = application as? MyMusicApp ?: return
        scope.launch {
            val ok = runCatching { app.musicViewModel.widgetTransport(action) }.getOrDefault(false)
            if (!ok) Toast.makeText(this@PlaybackIslandService, "暂时无法控制播放，请打开 myMusic 重试", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openPlayer() {
        runCatching { startActivity(WidgetLinks.intent(this, WidgetTarget.Player)) }
            .onFailure { Toast.makeText(this, "请从桌面打开 myMusic", Toast.LENGTH_SHORT).show() }
    }

    private fun closeFromOverlay() {
        val app = application as? MyMusicApp
        scope.launch {
            if (app != null) {
                withContext(Dispatchers.IO) { app.settings.playbackIslandMode(PlaybackIslandMode.Off) }
            }
            Toast.makeText(this@PlaybackIslandService, "悬浮播放岛已关闭", Toast.LENGTH_SHORT).show()
            stopSelf()
        }
    }

    /** 照屏幕重新落位。位置和宽度都没变就不动窗口：每动一次系统都会再派发一轮 insets，空转会转个没完。 */
    private fun updateWindowLayout() {
        val panel = root ?: return
        if (!panel.isAttachedToWindow || !::params.isInitialized) return
        val metrics = resources.displayMetrics
        val width = playbackIslandWidth(metrics.widthPixels, metrics.density)
        val x = ((metrics.widthPixels - width) / 2).coerceAtLeast(0)
        val y = defaultTopMargin()
        if (params.width == width && params.x == x && params.y == y) return
        params.width = width
        params.x = x
        params.y = y
        relayout()
    }

    /** 让窗口按内容重新量一遍（展开 / 收起控制条后高度变了）。 */
    private fun relayout() {
        val panel = root ?: return
        if (!panel.isAttachedToWindow || !::params.isInitialized) return
        runCatching { windowManager.updateViewLayout(panel, params) }
    }

    private fun defaultTopMargin(): Int {
        val density = resources.displayMetrics.density
        return playbackIslandTop(statusBarHeight(windowManager, resources), density)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateWindowLayout()
    }

    private fun removeOverlay() {
        root?.let { panel ->
            if (panel.isAttachedToWindow) runCatching { windowManager.removeView(panel) }
        }
        clearViewReferences()
    }

    private fun clearViewReferences() {
        coverJob?.cancel()
        coverJob = null
        root = null
        coverImage = null
        titleText = null
        artistText = null
        compactPlay = null
        expandedPlay = null
        previousButton = null
        nextButton = null
        controls = null
        progress = null
        controlsVisible = false
        collapseAt = Long.MAX_VALUE
    }

    override fun onDestroy() {
        removeOverlay()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_MODE = "playback_island_mode"
        private const val CONTROLS_VISIBLE_MS = 5_000L
        private const val COVER_REQUEST_PX = 192
        private const val DISABLED_ALPHA = 0.3f
        private val BACKGROUND = 0xF21B1B1F.toInt()
        private val SECONDARY = 0xCCFFFFFF.toInt()
        private val COVER_PLACEHOLDER = 0xFF35343A.toInt()
        private val PROGRESS_TRACK = 0x40FFFFFF

        fun hasPermission(context: Context): Boolean = Settings.canDrawOverlays(context)

        fun permissionIntent(context: Context): Intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            "package:${context.packageName}".toUri(),
        )

        /** 返回系统是否接受了本次同步；自动使用原生岛和主动关闭都算成功。 */
        fun sync(context: Context, mode: PlaybackIslandMode): Boolean {
            val app = context.applicationContext
            val nativeSupported = PlaybackIslandSupport.detect(app).supported
            val requested = floatingIslandRequested(mode, nativeSupported, app.isTelevision())
            if (!requested || !hasPermission(app)) {
                stop(app)
                return !requested
            }
            val intent = Intent(app, PlaybackIslandService::class.java).putExtra(EXTRA_MODE, mode.name)
            return runCatching { app.startService(intent); true }.getOrDefault(false)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PlaybackIslandService::class.java))
        }
    }
}

private fun String?.toPlaybackIslandMode(): PlaybackIslandMode =
    PlaybackIslandMode.entries.firstOrNull { it.name == this } ?: PlaybackIslandMode.Off

/**
 * 整块屏幕的状态栏高度。
 *
 * 不能读悬浮窗自己的 root insets：系统按窗口当前所在位置下发 insets，窗口在状态栏下方时状态栏 inset 是 0，
 * 挪上去压到状态栏后又变成重叠的那一截；照它定位就会每帧在两个位置之间来回跳（#196）。
 * API 30 起读屏幕级 WindowMetrics（和窗口自己在哪无关），更早的系统读框架的状态栏高度资源。
 */
internal fun statusBarHeight(windowManager: WindowManager, resources: Resources): Int {
    if (Build.VERSION.SDK_INT >= 30) {
        val top = runCatching {
            windowManager.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.statusBars()).top
        }.getOrNull()
        if (top != null) return top
    }
    val id = resources.getIdentifier("status_bar_height", "dimen", "android")
    return if (id == 0) (24f * resources.displayMetrics.density).toInt() else resources.getDimensionPixelSize(id)
}
