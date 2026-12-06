package com.github.mytv.music.widget

import android.content.Context
import android.content.Intent
import androidx.glance.action.Action
import androidx.glance.appwidget.action.actionStartActivity

/**
 * 组件上的点击。播放、切歌、收藏、榜单 / 歌单 / 听歌模式起播、刷新榜单都交给透明的
 * [WidgetActionActivity] 在后台做，不打开 App；封面、标题、搜索这些打开 App 的指定页面。
 *
 * 不用 Glance 的 actionRunCallback：它发的是广播 PendingIntent，HyperOS 上桌面只送达 Activity
 * 点击，广播式按键按了没反应（issue #75，小米 17）。
 */
object WidgetActions {
    fun transport(context: Context, command: String): Action =
        command(context, WidgetActionActivity.ACTION_TRANSPORT) {
            putExtra(WidgetActionActivity.EXTRA_COMMAND, command)
        }

    fun transportActions(context: Context, live: Boolean, hasPrevious: Boolean, hasNext: Boolean) = TransportActions(
        play = transport(context, "play"),
        previous = if (hasPrevious || !live) transport(context, "previous") else null,
        next = if (hasNext || !live) transport(context, "next") else null,
    )

    fun favorite(context: Context): Action = command(context, WidgetActionActivity.ACTION_FAVORITE)

    /** 从 [startKey] 那首开始放整张榜单（[chart]）或歌单；[startKey] 为空时从第一首，[shuffle] 时随机。 */
    fun playList(context: Context, appWidgetId: Int, chart: Boolean, startKey: String? = null, shuffle: Boolean = false): Action =
        command(context, WidgetActionActivity.ACTION_PLAY_LIST) {
            putExtra(WidgetActionActivity.EXTRA_WIDGET_ID, appWidgetId)
            putExtra(WidgetActionActivity.EXTRA_CHART, chart)
            putExtra(WidgetActionActivity.EXTRA_START_KEY, startKey.orEmpty())
            putExtra(WidgetActionActivity.EXTRA_SHUFFLE, shuffle)
        }

    fun playMode(context: Context, appWidgetId: Int): Action =
        command(context, WidgetActionActivity.ACTION_PLAY_MODE) {
            putExtra(WidgetActionActivity.EXTRA_WIDGET_ID, appWidgetId)
        }

    fun refreshCharts(context: Context): Action = command(context, WidgetActionActivity.ACTION_REFRESH_CHARTS)

    fun open(context: Context, target: WidgetTarget): Action = actionStartActivity(WidgetLinks.intent(context, target))

    private fun command(context: Context, action: String, extras: Intent.() -> Unit = {}): Action =
        actionStartActivity(
            Intent(context, WidgetActionActivity::class.java).apply {
                this.action = action
                // 独立任务 + 无动画 + 透明主题：点组件时桌面上不闪任何界面
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                extras()
            },
        )
}
