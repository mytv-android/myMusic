package com.github.mytv.music.data.sync

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 手机点歌看到的一首歌：[key] 就是 Song.key，手机按它指认队列里的歌。 */
internal data class TvQueueSong(val key: String, val name: String, val artist: String)

/** 电视播放队列此刻的样子，手机点歌页每 2 秒拉一次。 */
internal data class TvQueueState(
    val current: TvQueueSong? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** 当前这首之后的队列（列表顺序），最多 [TV_QUEUE_LIMIT] 首。 */
    val upcoming: List<TvQueueSong> = emptyList(),
    /** [upcoming] 之后还有多少首没发。 */
    val more: Int = 0,
)

/** 一次最多发给手机的「接下来」首数：整张歌单上千首时每 2 秒一份就太重了。 */
internal const val TV_QUEUE_LIMIT = 100

/** 手机点歌的操作，电视在主线程执行。 */
internal sealed interface TvQueueCommand {
    /** 点歌：[next] 是排到下一首，否则接到队尾。 */
    data class Order(val track: com.github.mytv.music.aggregate.CanonicalTrack, val next: Boolean) : TvQueueCommand

    /** 调整顺序：[to] 是 next（下一首播放）、up（上移）或 down（下移）。 */
    data class Move(val key: String, val to: String) : TvQueueCommand

    data class Remove(val key: String) : TvQueueCommand

    /** 立即播放队列里的这一首。 */
    data class Play(val key: String) : TvQueueCommand

    /** previous、toggle（播放 / 暂停）、next。 */
    data class Control(val action: String) : TvQueueCommand

    companion object {
        val MOVES = setOf("next", "up", "down")
        val CONTROLS = setOf("previous", "toggle", "next")
    }
}

/** 执行结果：成功时 [message] 弹在手机上（为空就不弹）；失败时它是原因。 */
internal data class TvPanelReply(val ok: Boolean, val message: String? = null)

internal fun TvQueueState.toJson(): JsonObject = buildJsonObject {
    // put 返回旧值，不能接 ?: 写空；正在放的歌分开写
    val now = current
    if (now != null) put("current", now.toJson()) else put("current", null as String?)
    put("playing", playing)
    put("positionMs", positionMs)
    put("durationMs", durationMs)
    put("upcoming", buildJsonArray { upcoming.forEach { add(it.toJson()) } })
    put("more", more)
}

private fun TvQueueSong.toJson() = buildJsonObject {
    put("key", key)
    put("name", name)
    put("artist", artist)
}
