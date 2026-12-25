package com.github.mytv.music.ui

import android.content.Intent

/** 冷启动落点：四个顶层入口，或者启动后直接盖在上面的播放页 / 海报墙。id 存在设置 `startup_tab` 里。 */
enum class StartupPage(val id: String, val label: String, val tab: TopTab? = null) {
    Charts(TopTab.Charts.route, TopTab.Charts.label, TopTab.Charts),
    Playlists(TopTab.Playlists.route, TopTab.Playlists.label, TopTab.Playlists),
    Search(TopTab.Search.route, TopTab.Search.label, TopTab.Search),
    Library(TopTab.Library.route, TopTab.Library.label, TopTab.Library),
    Player("player", "播放页"),
    PosterWall("poster_wall", "海报墙"),
    ;

    /** 启动后要盖在首页上的整页（播放页 / 海报墙）。 */
    val isOverlay: Boolean get() = this == Player || this == PosterWall

    companion object {
        fun byId(id: String?): StartupPage? = entries.firstOrNull { it.id == id?.trim() }
    }
}

/** 导航栏里实际显示的入口：去掉设置里隐藏的；「我的」是设置入口，永远显示。 */
fun visibleTopTabs(hiddenTabs: Set<String>): List<TopTab> =
    TopTab.entries.filter { it == TopTab.Library || it.route !in hiddenTabs }

/** 冷启动的底层入口：设置里选中的入口被隐藏或认不出来时，落到第一个可见入口。 */
fun startupTabFor(startup: String?, hiddenTabs: Set<String>): TopTab {
    val visible = visibleTopTabs(hiddenTabs)
    return visible.firstOrNull { it.route == startup } ?: visible.first()
}

/**
 * 这次入口是不是「从桌面打开应用」。有的电视桌面拉起应用时用的 Intent 不是 ACTION_MAIN（甚至没有 action），
 * 所以反过来认：只有带明确落点的入口——小组件目标、查看 / 分享文件——不算，其余都按启动处理。
 */
fun isLauncherEntry(action: String?, hasWidgetTarget: Boolean): Boolean =
    !hasWidgetTarget && action !in setOf(Intent.ACTION_VIEW, Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)
