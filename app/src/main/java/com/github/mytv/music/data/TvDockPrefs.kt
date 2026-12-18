package com.github.mytv.music.data

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey

/** 电视播放页控制条右侧的动作。[id] 会写入本机设置，改名时不能改 id。 */
enum class TvDockAction(val id: String, val label: String) {
    Timer("timer", "定时关闭"),
    Speed("speed", "播放速度"),
    Favorite("favorite", "收藏"),
    AddToPlaylist("add_to_playlist", "加到歌单"),
    Queue("queue", "播放队列"),
    PosterWall("poster_wall", "海报墙"),
    Source("source", "换音源"),
    Karaoke("karaoke", "伴唱"),
    Quality("quality", "当前歌曲音质"),
    LyricOffset("lyric_offset", "歌词延迟"),
    Artist("artist", "歌手"),
    Animation("animation", "歌词动画"),
    ;

    companion object {
        fun byId(id: String): TvDockAction? = entries.firstOrNull { it.id == id.trim() }
    }
}

/** 只记隐藏项：默认全部显示，以后新增动作也会默认显示。 */
data class TvDockPrefs(val hidden: Set<TvDockAction> = emptySet()) {
    fun isVisible(action: TvDockAction): Boolean = action !in hidden
}

/** DataStore 里的 tv_dock_hidden 键和编解码。缺键、空串都表示没有隐藏项。 */
object TvDockPrefsCodec {
    val hidden = stringPreferencesKey("tv_dock_hidden")

    fun read(values: Preferences): TvDockPrefs = TvDockPrefs(parseHidden(values[hidden]))

    fun write(values: MutablePreferences, prefs: TvDockPrefs) {
        values[hidden] = formatHidden(prefs.hidden)
    }

    /** 空白 id、未知 id 直接丢弃；重复 id 只保留一次。 */
    internal fun parseHidden(raw: String?): Set<TvDockAction> {
        if (raw.isNullOrBlank()) return emptySet()
        return raw.split(',').mapNotNullTo(linkedSetOf()) { TvDockAction.byId(it) }
    }

    /** 始终按动作声明顺序写，避免 Set 的遍历顺序影响落盘内容。 */
    internal fun formatHidden(hidden: Set<TvDockAction>): String =
        TvDockAction.entries.filter { it in hidden }.joinToString(",") { it.id }
}
