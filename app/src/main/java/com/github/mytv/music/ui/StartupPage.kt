package com.github.mytv.music.ui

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

/** 导航栏里实际显示的入口：去掉设置里隐藏的；旧数据里全部隐藏时回退到全部。 */
fun visibleTopTabs(hiddenTabs: Set<String>): List<TopTab> =
    TopTab.entries.filter { it.route !in hiddenTabs }.ifEmpty { TopTab.entries }

/** 冷启动的底层入口：设置里选中的入口被隐藏或认不出来时，落到第一个可见入口。 */
fun startupTabFor(startup: String?, hiddenTabs: Set<String>): TopTab {
    val visible = visibleTopTabs(hiddenTabs)
    return visible.firstOrNull { it.route == startup } ?: visible.first()
}
