package com.github.mytv.music.data.stats

import com.github.mytv.music.data.PlayEventEntity
import com.github.mytv.music.data.PlayStatsDao
import com.github.mytv.music.data.PlayTrackSnapshotEntity
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.local.forStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * 把播放进度帧写成本机统计。所有数据库写入走一个串行队列：先落盘再更新，
 * 不会出现“进度更新跑在插入前面”的乱序；进程被杀最多丢最后 10 秒。
 */
class PlayStatsRecorder(
    private val dao: PlayStatsDao,
    private val scope: CoroutineScope,
    private val json: Json,
    private val enabled: () -> Boolean,
) {
    private sealed interface Write {
        val snapshot: PlaySessionSnapshot
        val withSnapshot: Boolean

        data class Progress(
            override val snapshot: PlaySessionSnapshot,
            override val withSnapshot: Boolean,
        ) : Write

        data class Finish(
            override val snapshot: PlaySessionSnapshot,
            override val withSnapshot: Boolean,
        ) : Write
    }

    private val tracker = PlaySessionTracker()
    private val writes = Channel<Write>(Channel.UNLIMITED)
    private var cachedTrack: PlayTrackInfo? = null
    private var snapshotQueuedFor: String? = null
    private var lastFlushElapsed = 0L

    init {
        scope.launch(Dispatchers.IO) {
            for (write in writes) {
                runCatching { persist(write) }
            }
        }
    }

    /** 播放器每 100ms 调一次；[ended] 是队列末尾自然播完。 */
    fun onFrame(
        song: Song,
        playing: Boolean,
        positionMs: Long,
        durationMs: Long,
        elapsedRealtime: Long,
        ended: Boolean,
    ) {
        if (!enabled()) {
            tracker.reset()
            cachedTrack = null
            return
        }
        val track = trackInfo(song)
        val result = tracker.onFrame(
            track = track,
            playing = playing,
            positionMs = positionMs,
            durationMs = durationMs,
            elapsedRealtime = elapsedRealtime,
            wallClock = System.currentTimeMillis(),
            ended = ended,
        )
        result.finished?.let { enqueue(write = Write.Finish(it, withSnapshot(it))) }
        result.started?.let {
            lastFlushElapsed = elapsedRealtime
            snapshotQueuedFor = null
        }
        if (result.progressed && tracker.hasSession && elapsedRealtime - lastFlushElapsed >= FLUSH_MS) {
            tracker.snapshot()?.let { enqueue(Write.Progress(it, withSnapshot(it))) }
            lastFlushElapsed = elapsedRealtime
        }
    }

    /**
     * 播放器换歌。自动接歌 / 单曲循环 completed=true，用户点下一首或换队列 false；
     * 同一首的音质替换会被 tracker 忽略。
     */
    fun onTrackTransition(newKey: String, completed: Boolean) {
        tracker.onTrackTransition(newKey, completed)?.let { enqueue(Write.Finish(it, withSnapshot(it))) }
    }

    /** 关掉记录时收尾当前会话，已经听的部分不丢。 */
    fun stop() {
        tracker.snapshot()?.let { enqueue(Write.Finish(it, withSnapshot(it))) }
        tracker.reset()
        cachedTrack = null
        snapshotQueuedFor = null
    }

    private fun withSnapshot(snapshot: PlaySessionSnapshot): Boolean {
        if (snapshot.track.payload.isBlank()) return false
        if (snapshotQueuedFor == snapshot.track.key) return false
        snapshotQueuedFor = snapshot.track.key
        return true
    }

    private fun enqueue(write: Write) {
        if (write.snapshot.playedMs <= 0) return
        writes.trySend(write)
    }

    private fun trackInfo(song: Song): PlayTrackInfo {
        cachedTrack?.takeIf { it.key == song.key }?.let { return it }
        val payload = runCatching { json.encodeToString(Song.serializer(), song.forStorage()) }.getOrDefault("")
        return PlayTrackInfo(
            key = song.key,
            source = song.source,
            title = song.title,
            artist = song.artist,
            album = song.album,
            albumId = song.albumId,
            cover = song.cover,
            durationMs = song.duration * 1000L,
            payload = payload,
        ).also { cachedTrack = it }
    }

    private suspend fun persist(write: Write) {
        val snapshot = write.snapshot
        if (snapshot.playedMs <= 0) return
        dao.putEvent(
            PlayEventEntity(
                id = snapshot.id,
                trackKey = snapshot.track.key,
                source = snapshot.track.source,
                title = snapshot.track.title,
                artist = snapshot.track.artist,
                album = snapshot.track.album,
                albumId = snapshot.track.albumId,
                cover = snapshot.track.cover,
                durationMs = snapshot.track.durationMs,
                startedAt = snapshot.startedAt,
                day = snapshot.day,
                hour = snapshot.hour,
                playedMs = snapshot.playedMs,
                completed = snapshot.completed,
            )
        )
        if (write.withSnapshot) {
            dao.putTrackSnapshot(
                PlayTrackSnapshotEntity(
                    trackKey = snapshot.track.key,
                    payload = snapshot.track.payload,
                    updatedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    private companion object {
        const val FLUSH_MS = 10_000L
    }
}
