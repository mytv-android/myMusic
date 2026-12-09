package com.github.mytv.music.data.stats

import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** 起播时定格的曲目信息；payload 是 [com.github.mytv.music.data.local.forStorage] 后的 Song JSON。 */
data class PlayTrackInfo(
    val key: String,
    val source: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String,
    val cover: String,
    val durationMs: Long,
    val payload: String,
)

data class PlaySessionSnapshot(
    val id: String,
    val track: PlayTrackInfo,
    val startedAt: Long,
    val day: String,
    val hour: Int,
    val playedMs: Long,
    val completed: Boolean,
)

data class PlayFrameResult(
    val finished: PlaySessionSnapshot? = null,
    val started: PlaySessionSnapshot? = null,
    /** 这一帧真的累加了收听时长，调用方可以按 10 秒节流落盘。 */
    val progressed: Boolean = false,
)

/**
 * 把播放器每 100ms 的进度帧折叠成“一次连续播放”。纯逻辑，不碰数据库，方便单测。
 *
 * - 只在 playing 时按进度差累计，单帧最多认 [maxDeltaMs]，拖进度条不会变成“听了很多”；
 * - 暂停超过 [pauseTimeoutMs] 结束会话，恢复后另起一次；
 * - 同一首位置往回跳超过 [repeatJumpMs] 视为单曲循环的新一轮；
 * - 自然播完 / 自动接下一首由调用方通过 [onTrackTransition] 标记 completed。
 */
class PlaySessionTracker(
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val pauseTimeoutMs: Long = 5 * 60_000L,
    private val maxDeltaMs: Long = 500L,
    private val repeatJumpMs: Long = 3_000L,
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
) {
    private data class Session(
        val id: String,
        val track: PlayTrackInfo,
        val startedAt: Long,
        val day: String,
        val hour: Int,
    )

    private var session: Session? = null
    private var playedMs = 0L
    private var latestDurationMs = 0L
    private var lastPosition: Long? = null
    private var pausedSince: Long? = null

    val hasSession: Boolean get() = session != null
    val currentPlayedMs: Long get() = playedMs

    fun onFrame(
        track: PlayTrackInfo,
        playing: Boolean,
        positionMs: Long,
        durationMs: Long,
        elapsedRealtime: Long,
        wallClock: Long,
        ended: Boolean,
    ): PlayFrameResult {
        if (ended) {
            val finished = finish(completed = true)
            lastPosition = positionMs
            pausedSince = null
            return PlayFrameResult(finished = finished)
        }
        if (!playing) {
            if (pausedSince == null) pausedSince = elapsedRealtime
            // 暂停时跳转不参与计时；把锚点跟过去，恢复后不会补算这段。
            lastPosition = positionMs
            val current = session ?: return PlayFrameResult()
            if (elapsedRealtime - (pausedSince ?: elapsedRealtime) >= pauseTimeoutMs) {
                return PlayFrameResult(finished = finish(completed = false))
            }
            return PlayFrameResult()
        }
        pausedSince = null
        var finished: PlaySessionSnapshot? = null
        var started: PlaySessionSnapshot? = null
        var progressed = false
        val current = session
        when {
            current == null -> started = start(track, positionMs, durationMs, wallClock)
            current.track.key != track.key -> {
                finished = finish(completed = false)
                started = start(track, positionMs, durationMs, wallClock)
            }
            else -> {
                if (durationMs > 0) {
                    latestDurationMs = durationMs
                    if (durationMs != current.track.durationMs) {
                        // 在线流起播时平台常给不出时长，播放器准备好后补上；写库和 50% 门槛都用它。
                        session = current.copy(track = current.track.copy(durationMs = durationMs))
                    }
                }
                val last = lastPosition
                if (last != null && positionMs < last - repeatJumpMs) {
                    val completed = latestDurationMs > 0 && last >= latestDurationMs - 2_000
                    finished = finish(completed)
                    started = start(track, positionMs, durationMs, wallClock)
                } else if (last != null) {
                    val delta = positionMs - last
                    if (delta in 1..maxDeltaMs) {
                        playedMs += delta
                        progressed = true
                    }
                }
            }
        }
        lastPosition = positionMs
        return PlayFrameResult(finished = finished, started = started, progressed = progressed)
    }

    /**
     * 播放器换歌时调用。下一首和当前是同一首（音质替换、预解析换地址）时忽略；
     * 用户点下一首 / 换队列传 false，自动接歌和单曲循环传 true。
     */
    fun onTrackTransition(newKey: String, completed: Boolean): PlaySessionSnapshot? {
        val current = session ?: return null
        if (current.track.key == newKey) return null
        val snapshot = finish(completed)
        lastPosition = null
        return snapshot
    }

    /** 当前会话的快照，不清空；调用方用于 10 秒一次的落盘。 */
    fun snapshot(): PlaySessionSnapshot? = session?.let { current(it, completed = false) }

    fun reset() {
        session = null
        playedMs = 0
        latestDurationMs = 0
        lastPosition = null
        pausedSince = null
    }

    private fun start(track: PlayTrackInfo, positionMs: Long, durationMs: Long, wallClock: Long): PlaySessionSnapshot {
        val time = Instant.ofEpochMilli(wallClock).atZone(zone)
        session = Session(
            id = idFactory(),
            track = track.copy(durationMs = if (durationMs > 0) durationMs else track.durationMs),
            startedAt = wallClock,
            day = time.toLocalDate().toString(),
            hour = time.hour,
        )
        playedMs = 0
        latestDurationMs = durationMs.coerceAtLeast(0)
        lastPosition = positionMs
        pausedSince = null
        return current(session!!, completed = false)
    }

    private fun finish(completed: Boolean): PlaySessionSnapshot? {
        val current = session ?: return null
        val snapshot = current(current, completed)
        session = null
        playedMs = 0
        latestDurationMs = 0
        lastPosition = null
        pausedSince = null
        return snapshot
    }

    private fun current(session: Session, completed: Boolean) = PlaySessionSnapshot(
        id = session.id,
        track = session.track,
        startedAt = session.startedAt,
        day = session.day,
        hour = session.hour,
        playedMs = playedMs,
        completed = completed,
    )
}
