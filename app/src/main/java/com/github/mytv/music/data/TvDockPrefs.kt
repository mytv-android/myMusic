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
    Harness("harness", "myHarness"),
    // 新动作接在末尾，已有动作的默认顺序和数字快捷键编号不变
    ;

    companion object {
        fun byId(id: String): TvDockAction? = entries.firstOrNull { it.id == id.trim() }
    }
}

/** 控制条上「上一首 / 播放 / 下一首」这组键的位置。[id] 会写入本机设置。 */
enum class TvTransportAlign(val id: String, val label: String) {
    Start("start", "左"),
    Center("center", "居中"),
    End("end", "右"),
    ;

    companion object {
        fun byId(id: String?): TvTransportAlign = entries.firstOrNull { it.id == id?.trim() } ?: Start
    }
}

/**
 * 控制条的本机设置。默认全部显示、按声明顺序、传输键在左。
 * [order] 只记用户排过的顺序：没出现在里面的动作（包括以后新增的）按声明顺序接在后面，见 [arranged]。
 */
data class TvDockPrefs(
    val hidden: Set<TvDockAction> = emptySet(),
    val order: List<TvDockAction> = emptyList(),
    val transport: TvTransportAlign = TvTransportAlign.Start,
) {
    fun isVisible(action: TvDockAction): Boolean = action !in hidden

    /** 全部动作的排列（含隐藏的），从左到右。 */
    val arranged: List<TvDockAction>
        get() {
            val head = order.distinct()
            return head + TvDockAction.entries.filter { it !in head }
        }

    /** 排序键：控制条按它从左到右摆，数字快捷键也按它编号。 */
    fun rank(action: TvDockAction): Int = arranged.indexOf(action)

    /** [action] 在排列里挪 [delta] 位（负数往左 / 上），到头就不动。 */
    fun move(action: TvDockAction, delta: Int): TvDockPrefs {
        val list = arranged.toMutableList()
        val from = list.indexOf(action)
        val to = (from + delta).coerceIn(0, list.lastIndex)
        if (from < 0 || from == to) return this
        list.add(to, list.removeAt(from))
        return copy(order = list)
    }

    /** 和默认不一样（隐藏过、排过序或挪过传输键）：「恢复默认」才可点。 */
    val customized: Boolean
        get() = hidden.isNotEmpty() || arranged != TvDockAction.entries || transport != TvTransportAlign.Start
}

/**
 * DataStore 里的控制条键和编解码：tv_dock_hidden（隐藏项）、tv_dock_order（排序）、tv_dock_transport（传输键位置）。
 * 缺键、空串都表示默认。
 */
object TvDockPrefsCodec {
    val hidden = stringPreferencesKey("tv_dock_hidden")
    val order = stringPreferencesKey("tv_dock_order")
    val transport = stringPreferencesKey("tv_dock_transport")

    fun read(values: Preferences): TvDockPrefs = TvDockPrefs(
        hidden = parseHidden(values[hidden]),
        order = parseOrder(values[order]),
        transport = TvTransportAlign.byId(values[transport]),
    )

    fun write(values: MutablePreferences, prefs: TvDockPrefs) {
        values[hidden] = formatHidden(prefs.hidden)
        values[order] = formatOrder(prefs)
        values[transport] = prefs.transport.id
    }

    /** 空白 id、未知 id 直接丢弃；重复 id 只保留一次。 */
    internal fun parseHidden(raw: String?): Set<TvDockAction> {
        if (raw.isNullOrBlank()) return emptySet()
        return raw.split(',').mapNotNullTo(linkedSetOf()) { TvDockAction.byId(it) }
    }

    /** 始终按动作声明顺序写，避免 Set 的遍历顺序影响落盘内容。 */
    internal fun formatHidden(hidden: Set<TvDockAction>): String =
        TvDockAction.entries.filter { it in hidden }.joinToString(",") { it.id }

    /** 未知、重复 id 丢掉；排出来和默认一样就当没排过（读回来和 [TvDockPrefs] 默认值相等）。 */
    internal fun parseOrder(raw: String?): List<TvDockAction> {
        if (raw.isNullOrBlank()) return emptyList()
        val parsed = raw.split(',').mapNotNull { TvDockAction.byId(it) }.distinct()
        return if (TvDockPrefs(order = parsed).arranged == TvDockAction.entries) emptyList() else parsed
    }

    /** 写完整排列；默认顺序写空串。 */
    internal fun formatOrder(prefs: TvDockPrefs): String {
        val arranged = prefs.arranged
        return if (arranged == TvDockAction.entries) "" else arranged.joinToString(",") { it.id }
    }
}
