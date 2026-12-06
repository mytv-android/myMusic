package com.github.mytv.music.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json

/**
 * 组件上不打开 App 的点击（播放/上一首/下一首、收藏、榜单和歌单的行、听歌模式、刷新榜单）都从这里执行。
 *
 * Glance 的 actionRunCallback 发的是广播 PendingIntent；HyperOS 上桌面只把打开 App 的 Activity 点击
 * 送达，广播点了没反应。小米的小部件规范也只推荐 PendingIntent 指向 Activity，所以用一个透明、
 * 无动画、独立任务的 Activity 接住这些点击，做完立即 finish，界面上看不到任何东西。
 */
class WidgetActionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as? MyMusicApp
        if (app == null) {
            finish()
            return
        }
        val data: Intent = intent
        // appScope 跟着进程走；Activity 自己等结果出来后关掉，工作期间进程保持在前台
        app.appScope.launch {
            // 点击失败不该把进程带崩：关掉跳板就算了，和原来广播回调里的兜底一致
            runCatching { withTimeoutOrNull(TIMEOUT_MS) { run(app, data) } }
            finish()
        }
    }

    private suspend fun run(app: MyMusicApp, intent: Intent) {
        when (intent.action) {
            ACTION_TRANSPORT -> {
                val command = intent.getStringExtra(EXTRA_COMMAND) ?: return
                val ok = app.musicViewModel.widgetTransport(command)
                if (!ok && command == "play") notifyFailure(app, "暂时放不了这首")
            }
            ACTION_FAVORITE -> app.musicViewModel.toggleFavoriteFromWidget()
            ACTION_PLAY_LIST -> {
                val id = intent.widgetId() ?: return
                val chart = intent.getBooleanExtra(EXTRA_CHART, false)
                val songs = if (chart) chartSongs(app, id) else listSongs(app, id)
                if (songs.isEmpty()) return
                val start = intent.getStringExtra(EXTRA_START_KEY)?.takeIf { it.isNotBlank() }
                val shuffle = intent.getBooleanExtra(EXTRA_SHUFFLE, false)
                val ok = app.musicViewModel.playListFromWidget(songs, start, shuffle)
                if (!ok) notifyFailure(app, "暂时放不了这首")
            }
            ACTION_PLAY_MODE -> {
                val id = intent.widgetId() ?: return
                val data = WidgetData.get(app)
                val settings = data.settings.value ?: return
                val (provider, mode) = ModeStore.resolve(app, WidgetPrefs.get(app, id), settings.cookies, ModeStore.providers(app)) ?: return
                val ok = app.musicViewModel.playModeFromWidget(provider, mode)
                if (ok) return
                // 平台说要登录：组件换成“去登录”
                val notice = app.musicViewModel.state.value.playbackNotice
                if ("登录" in notice) ModeStore.markLoginRequired(mode.id) else notifyFailure(app, "「${mode.name}」暂时放不了")
            }
            ACTION_REFRESH_CHARTS -> ChartWidgetWorker.refreshNow(app)
        }
    }

    private fun chartSongs(app: MyMusicApp, appWidgetId: Int): List<Song> {
        val target = ChartStore.target(app, WidgetPrefs.get(app, appWidgetId)) ?: return emptyList()
        return ChartStore.read(app, target.source, target.id)?.songs.orEmpty()
    }

    private suspend fun listSongs(app: MyMusicApp, appWidgetId: Int): List<Song> {
        val data = WidgetData.get(app)
        return when (val source = WidgetPrefs.get(app, appWidgetId).list) {
            WidgetListSource.Favorites -> data.favorites.value
            WidgetListSource.History -> data.history.value
            is WidgetListSource.Local -> withContext(Dispatchers.IO) {
                app.database.library().entriesOnce(source.id).mapNotNull { runCatching { listJson.decodeFromString<Song>(it.payload) }.getOrNull() }
            }
        }
    }

    /** 放不出来时（没网、音源失效）给个提示：组件上看不到 App 里的错误条。 */
    private fun notifyFailure(app: MyMusicApp, fallback: String) {
        val notice = app.musicViewModel.state.value.playbackNotice.ifBlank { fallback }
        Toast.makeText(app, notice, Toast.LENGTH_SHORT).show()
    }

    private fun Intent.widgetId(): Int? =
        getIntExtra(EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            .takeUnless { it == AppWidgetManager.INVALID_APPWIDGET_ID }

    companion object {
        const val ACTION_TRANSPORT = "com.github.mytv.music.widget.TRANSPORT"
        const val ACTION_FAVORITE = "com.github.mytv.music.widget.FAVORITE"
        const val ACTION_PLAY_LIST = "com.github.mytv.music.widget.PLAY_LIST"
        const val ACTION_PLAY_MODE = "com.github.mytv.music.widget.PLAY_MODE"
        const val ACTION_REFRESH_CHARTS = "com.github.mytv.music.widget.REFRESH_CHARTS"

        const val EXTRA_COMMAND = "command"
        const val EXTRA_WIDGET_ID = "widgetId"
        const val EXTRA_START_KEY = "startKey"
        const val EXTRA_SHUFFLE = "shuffle"
        const val EXTRA_CHART = "chart"

        // 解析地址加起播最坏要十几秒；超时也收掉窗口，别让透明 Activity 一直留着
        private const val TIMEOUT_MS = 20_000L

        private val listJson = Json { ignoreUnknownKeys = true; explicitNulls = false }
    }
}
