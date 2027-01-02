package com.github.mytv.music.overlay

import android.animation.ValueAnimator
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.R
import com.github.mytv.music.data.FloatingLyricsAlignment
import com.github.mytv.music.data.FloatingLyricsStyle
import com.github.mytv.music.ui.player.LyricFontRuntime
import com.github.mytv.music.ui.player.LyricFonts
import com.github.mytv.music.ui.player.styledLyricTypeface
import com.github.mytv.music.ui.theme.isTelevision
import com.github.mytv.music.widget.PlaybackSnapshot
import com.github.mytv.music.widget.WidgetHub
import com.github.mytv.music.widget.WidgetLinks
import com.github.mytv.music.widget.WidgetTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 系统悬浮窗歌词。普通 started service 与已有媒体前台服务同进程，不再叠一张前台服务通知；
 * 用户授权、拖动、关闭都是显式操作，不用无障碍，也不会抢输入法焦点。
 */
class FloatingLyricsService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var root: View? = null
    private var lyricColumn: LinearLayout? = null
    private var primaryText: FloatingKaraokeText? = null
    private var secondaryTexts = emptyList<TextView>()
    private var playButton: ImageButton? = null
    private var nextButton: ImageButton? = null
    private var controlsRow: View? = null
    private var controlsVisible = false
    private var hideControlsAt = Long.MAX_VALUE
    private var nextPermissionCheckAt = 0L
    private var snapshot: PlaybackSnapshot? = null
    private var shown: FloatingLyricsContent? = null
    private var contentDirty = true
    private var reduceMotion = false
    private var styleReady = false
    private var observersStarted = false
    /** 设置里导入的歌词字体；换字体时跟着刷新。 */
    private var lyricFont: LyricFontRuntime? = null
    /** 设置里选的颜色和字号；改完立刻套到已经显示出来的文字上。 */
    private var style: FloatingLyricsStyle = FloatingLyricsStyle()
    private var locked = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(WindowManager::class.java) ?: run {
            stopSelf()
            return
        }
        windowManager = manager
        startObservers()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (isTelevision()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!hasPermission(this)) {
            reconcileRevokedAccess()
            return START_NOT_STICKY
        }
        if (root == null && !showOverlay()) {
            stopSelf()
            return START_NOT_STICKY
        }
        render()
        return START_STICKY
    }

    private fun reconcileRevokedAccess() {
        stopAfterPermissionRevoked(this)
    }

    private fun startObservers() {
        if (observersStarted) return
        observersStarted = true
        scope.launch {
            WidgetHub.playback.collect {
                snapshot = it
                contentDirty = true
                primaryText?.setTextColor(primaryTextColor())
                render()
            }
        }
        scope.launch {
            while (isActive) {
                val now = SystemClock.elapsedRealtime()
                render(now)
                delay(floatingLyricsRefreshDelay(shown, snapshot, now))
            }
        }
        val app = application as? MyMusicApp ?: return
        scope.launch {
            app.settings.state.map { it.lyricFonts }.distinctUntilChanged().collect { prefs ->
                val font = withContext(Dispatchers.IO) { LyricFonts.resolve(this@FloatingLyricsService, prefs) }
                lyricFont = font
                applyLyricFont()
            }
        }
        scope.launch {
            app.settings.state.map { it.floatingLyricsStyle to it.reduceMotion }.distinctUntilChanged().collect { (prefs, reduced) ->
                style = prefs
                reduceMotion = reduced
                val restorePosition = !styleReady
                styleReady = true
                if (!prefs.animateLines || reduced) resetLineAnimation()
                contentDirty = true
                applyStyle(restorePosition)
                render()
            }
        }
        scope.launch {
            app.settings.state.map { it.floatingLyricsLocked }.distinctUntilChanged().collect { value ->
                if (locked != value) updateWindowLock(value)
            }
        }
    }

    private fun applyWindowLock(target: Boolean) {
        val opacity = if (target && Build.VERSION.SDK_INT >= 31) {
            getSystemService(InputManager::class.java)?.maximumObscuringOpacityForTouch
        } else null
        params.flags = floatingLyricsWindowFlags(target)
        params.alpha = floatingLyricsWindowAlpha(target, opacity)
    }

    private fun updateWindowLock(target: Boolean) {
        val bar = root ?: run { locked = target; return }
        if (target) hideControls()
        applyWindowLock(target)
        if (runCatching { windowManager.updateViewLayout(bar, params) }.isSuccess) {
            locked = target
            _overlayLocked.value = target
        } else {
            // 更新失败时拆掉旧窗口，避免它继续挡住下层应用。
            runCatching { windowManager.removeViewImmediate(bar) }
            root = null
            _overlayAttached.value = false
            _overlayLocked.value = false
            stopSelf()
        }
    }

    private fun applyStyle(restorePosition: Boolean = false) {
        val alignment = when (style.alignment) {
            FloatingLyricsAlignment.Left -> Gravity.LEFT
            FloatingLyricsAlignment.Center -> Gravity.CENTER_HORIZONTAL
            FloatingLyricsAlignment.Right -> Gravity.RIGHT
        }
        primaryText?.apply {
            textSize = floatingLyricsPrimaryTextSize(style.fontScale)
            setTextColor(primaryTextColor())
            gravity = alignment
            maxLines = clampFloatingLyricsPrimaryMaxLines(style.primaryMaxLines)
        }
        for (secondary in secondaryTexts) {
            secondary.textSize = floatingLyricsSecondaryTextSize(style.fontScale)
            secondary.setTextColor(floatingLyricsTextColor(style.secondaryColor, style.textAlpha))
            secondary.gravity = alignment
        }
        // 背景只铺在悬浮条自己身上，不改变窗口透明度；锁定穿透仍由窗口 alpha 单独控制。
        root?.background = if (style.background) darkBackdrop() else null
        // 按钮是白色的，没开背景时自己垫一块深色底，浅色应用上才看得见。
        controlsRow?.background = if (style.background) null else darkBackdrop()
        updateWindowWidth(restorePosition)
    }

    private fun darkBackdrop() = GradientDrawable().apply {
        cornerRadius = 10f * resources.displayMetrics.density
        setColor(0x99000000.toInt())
    }

    private fun primaryTextColor(): Int {
        val track = snapshot
        val seed = track?.let {
            floatingLyricsCoverSeed(style.followCoverColor, it.seed, it.seedCover, it.song.cover)
        }
        return seed?.let(::floatingLyricsCoverTextColor)?.let { floatingLyricsTextColor(it, style.textAlpha) }
            ?: floatingLyricsTextColor(style.textColor, style.textAlpha)
    }

    private fun applyLyricFont() {
        primaryText?.typeface = styledLyricTypeface(lyricFont, 700)
        val secondaryTypeface = styledLyricTypeface(lyricFont, 400)
        secondaryTexts.forEach { it.typeface = secondaryTypeface }
    }

    private fun overlayWidth(screenWidth: Int): Int = floatingLyricsWidth(
        screenWidth,
        style.widthPercent,
        (resources.displayMetrics.density * 144).toInt(), // 四个 34dp 按钮和两侧内边距。
    )

    private fun updateWindowWidth(restorePosition: Boolean) {
        if (root == null) return
        val width = overlayWidth(resources.displayMetrics.widthPixels)
        if (params.width == width) return
        // 调宽时保留中心。首次异步读到样式时则恢复与该宽度配套的坐标。
        val centeredX = params.x + (params.width - width) / 2
        val prefs = getSharedPreferences(POSITION_PREFS, Context.MODE_PRIVATE)
        params.x = if (restorePosition && prefs.getInt(POSITION_WIDTH, -1) == width) {
            prefs.getInt(POSITION_X, centeredX)
        } else centeredX
        params.width = width
        clampIntoScreen(save = true)
    }

    private fun showOverlay(): Boolean {
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()
        val screenWidth = resources.displayMetrics.widthPixels
        val overlayWidth = overlayWidth(screenWidth)
        val centeredX = ((screenWidth - overlayWidth) / 2).coerceAtLeast(0)
        val preferences = getSharedPreferences(POSITION_PREFS, Context.MODE_PRIVATE)
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = null
            isClickable = true
        }

        val lyrics = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val primary = FloatingKaraokeText(this).apply {
            setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), TEXT_SHADOW)
            textAlignment = View.TEXT_ALIGNMENT_GRAVITY
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        lyrics.addView(primary, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val secondaries = List(2) {
            TextView(this).apply {
                setShadowLayer(dp(2).toFloat(), 0f, dp(1).toFloat(), TEXT_SHADOW)
                textAlignment = View.TEXT_ALIGNMENT_GRAVITY
                setSingleLine(true)
                ellipsize = TextUtils.TruncateAt.END
                visibility = View.GONE
                lyrics.addView(this, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
        }
        bar.addView(lyrics, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        fun button(icon: Int, description: String, action: () -> Unit): ImageButton = ImageButton(this).apply {
            setImageResource(icon)
            setColorFilter(Color.WHITE)
            background = null
            contentDescription = description
            setPadding(dp(6), dp(6), dp(6), dp(6))
            setOnClickListener { action() }
        }
        val play = button(android.R.drawable.ic_media_play, "播放或暂停") { transport("play") }
        val next = button(android.R.drawable.ic_media_next, "下一首") { transport("next") }
        val lock = button(R.drawable.ic_w_lock, "锁定桌面歌词", ::lockFromOverlay)
        lock.alpha = CONTROL_ALPHA
        val close = button(android.R.drawable.ic_menu_close_clear_cancel, "关闭悬浮歌词", ::closeFromOverlay)
        close.alpha = CONTROL_ALPHA
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            addView(play, LinearLayout.LayoutParams(dp(34), dp(34)))
            addView(next, LinearLayout.LayoutParams(dp(34), dp(34)))
            addView(lock, LinearLayout.LayoutParams(dp(34), dp(34)))
            addView(close, LinearLayout.LayoutParams(dp(34), dp(34)))
        }
        bar.addView(controls, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(2) })

        val type = if (Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        }
        params = WindowManager.LayoutParams(
            overlayWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            floatingLyricsWindowFlags(locked),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 31 && locked) {
                alpha = floatingLyricsWindowAlpha(locked, getSystemService(InputManager::class.java)?.maximumObscuringOpacityForTouch)
            }
            x = if (preferences.getInt(POSITION_WIDTH, -1) == overlayWidth) {
                preferences.getInt(POSITION_X, centeredX)
            } else {
                centeredX
            }
            y = preferences.getInt(POSITION_Y, dp(80))
        }
        attachDragging(bar)
        bar.setOnClickListener {
            if (controlsVisible) {
                runCatching { startActivity(WidgetLinks.intent(this, WidgetTarget.Lyrics)) }
            } else {
                showControls()
            }
        }
        // 系统接受 startService 仍可能挂窗失败，媒体卡片只根据实际挂载变化更新。
        bar.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                _overlayAttached.value = true
            }

            override fun onViewDetachedFromWindow(view: View) {
                _overlayAttached.value = false
            }
        })
        return runCatching {
            windowManager.addView(bar, params)
            root = bar
            _overlayLocked.value = locked
            lyricColumn = lyrics
            primaryText = primary
            secondaryTexts = secondaries
            playButton = play
            nextButton = next
            controlsRow = controls
            controlsVisible = false
            hideControlsAt = Long.MAX_VALUE
            applyStyle()
            applyLyricFont()
            bar.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                // 换行、副行或字号改变高度后再用实测尺寸夹紧，避免底部歌词被裁掉。
                if (bottom - top != oldBottom - oldTop) bar.post {
                    if (root === bar) clampIntoScreen(save = false)
                }
            }
            bar.post { if (root === bar) clampIntoScreen(save = false) }
            true
        }.getOrElse {
            root = null
            false
        }
    }

    private fun showControls() {
        controlsRow?.visibility = View.VISIBLE
        controlsVisible = true
        hideControlsAt = SystemClock.elapsedRealtime() + CONTROLS_VISIBLE_MS
        updateOverlayDescription()
        root?.post { clampIntoScreen(save = false) }
    }

    private fun hideControls() {
        if (!controlsVisible) return
        controlsRow?.visibility = View.GONE
        controlsVisible = false
        hideControlsAt = Long.MAX_VALUE
        updateOverlayDescription()
        root?.post { clampIntoScreen(save = false) }
    }

    private fun updateOverlayDescription() {
        val content = shown ?: return
        val interaction = if (controlsVisible) "点按歌词打开应用" else "点按显示播放控制"
        root?.contentDescription = (listOf(content.primary) + content.sublines).joinToString("，") +
            "。$interaction，拖动调整位置"
    }

    private fun attachDragging(bar: View) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        bar.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (moved || kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop) {
                        moved = true
                        params.x = startX + dx
                        params.y = startY + dy
                        clampIntoScreen(save = false)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) savePosition() else view.performClick()
                }
                MotionEvent.ACTION_CANCEL -> if (moved) savePosition()
            }
            true
        }
    }

    private fun clampIntoScreen(save: Boolean) {
        val bar = root ?: return
        val position = clampFloatingLyricsPosition(
            params.x,
            params.y,
            params.width,
            bar.height,
            resources.displayMetrics.widthPixels,
            resources.displayMetrics.heightPixels,
        )
        params.x = position.x
        params.y = position.y
        runCatching { windowManager.updateViewLayout(bar, params) }
        if (save) savePosition()
    }

    private fun savePosition() {
        if (!::params.isInitialized) return
        getSharedPreferences(POSITION_PREFS, Context.MODE_PRIVATE).edit()
            .putInt(POSITION_X, params.x)
            .putInt(POSITION_Y, params.y)
            .putInt(POSITION_WIDTH, params.width)
            .apply()
    }

    private fun render(now: Long = SystemClock.elapsedRealtime()) {
        if (root == null) return
        // 撤销权限时系统可能只隐藏窗口；按秒检查，避免每次歌词换句都查权限。
        if (now >= nextPermissionCheckAt) {
            nextPermissionCheckAt = now + 1_000L
            if (!hasPermission(this)) {
                reconcileRevokedAccess()
                return
            }
        }
        if (controlsVisible && now >= hideControlsAt) hideControls()
        val current = snapshot
        val position = current?.positionAt(now) ?: 0L
        val previous = shown
        // 字的范围只在换句或快照变化时计算，播放进度本身只触发重绘。
        if (contentDirty || previous == null || previous.nextStartMs?.let { position >= it } == true) {
            contentDirty = false
            val content = floatingLyricsContent(current, now, style)
            if (content != previous) updateContent(previous, content)
        }
        primaryText?.updateHighlight(shown?.words.orEmpty(), position)
    }

    private fun updateContent(previous: FloatingLyricsContent?, content: FloatingLyricsContent) {
        shown = content
        if (previous?.primary != content.primary) primaryText?.text = content.primary
        if (previous?.sublines != content.sublines) {
            secondaryTexts.forEachIndexed { index, view ->
                val line = content.sublines.getOrNull(index)
                view.text = line.orEmpty()
                view.visibility = if (line == null) View.GONE else View.VISIBLE
            }
        }
        val changedLine = previous?.songKey == content.songKey && previous?.lineStartMs != content.lineStartMs
        if (changedLine && content.lineStartMs != null && style.animateLines && !reduceMotion &&
            (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())
        ) {
            resetLineAnimation()
            lyricColumn?.apply {
                alpha = 0.6f
                translationY = 4 * resources.displayMetrics.density
                animate().alpha(1f).translationY(0f).setDuration(180).start()
            }
        }
        playButton?.apply {
            setImageResource(if (content.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
            isEnabled = content.canControl
            alpha = if (content.canControl) CONTROL_ALPHA else 0.25f
        }
        nextButton?.apply {
            isEnabled = content.canControl
            alpha = if (content.canControl) CONTROL_ALPHA else 0.25f
        }
        updateOverlayDescription()
    }

    private fun resetLineAnimation() {
        lyricColumn?.apply {
            animate().cancel()
            alpha = 1f
            translationY = 0f
        }
    }

    private fun transport(action: String) {
        showControls()
        val app = application as? MyMusicApp ?: return
        scope.launch {
            val ok = runCatching { app.musicViewModel.widgetTransport(action) }.getOrDefault(false)
            if (!ok) Toast.makeText(this@FloatingLyricsService, "暂时无法控制播放，请打开 myMusic 重试", Toast.LENGTH_SHORT).show()
        }
    }

    /** 只写设置，窗口由 startObservers 里的锁定监听切换；锁上后悬浮窗点不到了，要告诉用户去哪解锁。 */
    private fun lockFromOverlay() {
        val app = application as? MyMusicApp ?: return
        app.appScope.launch {
            app.settings.floatingLyricsLocked(true)
            if (withTimeoutOrNull(2_000) { overlayLocked.first { it } } == true) {
                Toast.makeText(app, "桌面歌词已锁定，可从系统媒体卡片解锁", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun closeFromOverlay() {
        val app = application as? MyMusicApp
        if (app == null) {
            stopSelf()
            return
        }
        app.appScope.launch {
            if (app.musicViewModel.setFloatingLyricsFromOverlay()) {
                Toast.makeText(this@FloatingLyricsService, "悬浮歌词已关闭", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (root == null) return
        val screenWidth = resources.displayMetrics.widthPixels
        val width = overlayWidth(screenWidth)
        if (params.width != width) {
            params.width = width
            params.x = (screenWidth - width) / 2
        }
        clampIntoScreen(save = true)
    }

    override fun onDestroy() {
        resetLineAnimation()
        // 同步移除后再确认关闭，避免 removeView 的延迟消息让卡片先于实际窗口报成功。
        root?.let { runCatching { windowManager.removeViewImmediate(it) } }
        _overlayAttached.value = root?.isAttachedToWindow == true && hasPermission(this)
        _overlayLocked.value = false
        root = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val POSITION_PREFS = "floating_lyrics_position"
        private const val POSITION_X = "x"
        private const val POSITION_Y = "y"
        private const val POSITION_WIDTH = "width"
        private const val CONTROLS_VISIBLE_MS = 3_000L
        private const val CONTROL_ALPHA = 0.72f
        private val TEXT_SHADOW = 0xE6000000.toInt()
        private val _overlayAttached = MutableStateFlow(false)
        internal val overlayAttached = _overlayAttached.asStateFlow()
        private val _overlayLocked = MutableStateFlow(false)
        internal val overlayLocked = _overlayLocked.asStateFlow()

        fun hasPermission(context: Context): Boolean = Settings.canDrawOverlays(context)

        /** 撤权由应用级作用域收尾，避免 stopService 销毁服务后取消设置回写。 */
        private fun stopAfterPermissionRevoked(context: Context): Boolean {
            _overlayAttached.value = false
            context.stopService(Intent(context, FloatingLyricsService::class.java))
            val app = (context as? MyMusicApp)
                ?: context.applicationContext as? MyMusicApp ?: return false
            // 关闭写入是幂等的；不能用进程级去重锁跳过新窗口的撤权收尾。
            app.appScope.launch {
                stopFloatingLyricsForRevokedPermission(
                    hasPermission = false,
                    overlayAttached = _overlayAttached,
                    saveEnabled = { withContext(Dispatchers.IO) { app.settings.floatingLyricsEnabled(it) } },
                )
            }
            return true
        }

        fun permissionIntent(context: Context): Intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )

        /** 返回系统是否接受了启动 / 停止；后台启动受限时由下次回到应用再补一次。 */
        fun sync(context: Context, enabled: Boolean): Boolean {
            val intent = Intent(context, FloatingLyricsService::class.java)
            if (context.isTelevision() || !enabled) {
                context.stopService(intent)
                return true
            }
            if (!hasPermission(context)) return stopAfterPermissionRevoked(context)
            return runCatching { context.startService(intent); true }.getOrDefault(false)
        }
    }
}
