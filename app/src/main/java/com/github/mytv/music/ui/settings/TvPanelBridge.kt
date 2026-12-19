package com.github.mytv.music.ui.settings

import com.github.mytv.music.data.Song
import com.github.mytv.music.data.sync.TV_QUEUE_LIMIT
import com.github.mytv.music.data.sync.TvPanelReply
import com.github.mytv.music.data.sync.TvQueueCommand
import com.github.mytv.music.data.sync.TvQueueSong
import com.github.mytv.music.data.sync.TvQueueState
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicUiState

private fun Song.queueSong() = TvQueueSong(key, title, artist)

/** 手机点歌每次拉状态时现拼：正在放的、之后的队列（列表顺序，同 App 的播放队列）。 */
internal fun tvQueueState(state: MusicUiState, positionMs: Long, limit: Int = TV_QUEUE_LIMIT): TvQueueState {
    val current = state.current
    val index = state.queue.indexOfFirst { it.key == current?.key }
    val upcoming = if (index >= 0) state.queue.drop(index + 1) else if (current == null) state.queue else emptyList()
    return TvQueueState(
        current = current?.queueSong(),
        playing = state.playing,
        positionMs = positionMs.coerceAtLeast(0L),
        durationMs = state.duration.coerceAtLeast(0L),
        upcoming = upcoming.take(limit).map { it.queueSong() },
        more = (upcoming.size - limit).coerceAtLeast(0),
    )
}

/** 在电视主线程执行手机点歌的一条操作，返回给手机看的话。 */
internal fun runTvQueueCommand(command: TvQueueCommand, state: MusicUiState, actions: MusicActions): TvPanelReply {
    val queue = state.queue
    val currentKey = state.current?.key
    val currentIndex = queue.indexOfFirst { it.key == currentKey }
    return when (command) {
        is TvQueueCommand.Order -> {
            val keys = command.track.sources.map { it.song.key }
            if (currentKey != null && currentKey in keys) {
                TvPanelReply(true, "「${command.track.title}」正在播放")
            } else {
                TvPanelReply(true, actions.orderTrack(command.track, command.next))
            }
        }
        is TvQueueCommand.Move -> {
            val at = queue.indexOfFirst { it.key == command.key }
            val title = queue.getOrNull(at)?.title.orEmpty()
            when {
                at < 0 -> TvPanelReply(false, "这首已经不在播放队列里")
                command.key == currentKey -> TvPanelReply(false, "这首正在播放")
                command.to == "next" -> when {
                    at == currentIndex + 1 -> TvPanelReply(true, "「$title」已经是下一首")
                    actions.moveQueueItemNext(at, command.key) == null -> TvPanelReply(false, "播放队列正在更新，请稍后再试")
                    else -> TvPanelReply(true, "「$title」下一首播放")
                }
                else -> {
                    val target = if (command.to == "up") at - 1 else at + 1
                    // 只在「接下来」里挪：上移不越过正在放的这首，下移到底为止
                    when {
                        command.to == "up" && target <= currentIndex -> TvPanelReply(false, "已经是下一首")
                        target !in queue.indices -> TvPanelReply(false, "已经是最后一首")
                        !actions.moveQueueItem(at, target, command.key) -> TvPanelReply(false, "播放队列正在更新，请稍后再试")
                        else -> TvPanelReply(true, null)
                    }
                }
            }
        }
        is TvQueueCommand.Remove -> {
            val at = queue.indexOfFirst { it.key == command.key }
            when {
                at < 0 -> TvPanelReply(true, null)
                command.key == currentKey -> TvPanelReply(false, "正在播放的歌不能删，切到下一首就行")
                actions.removeQueueIndex(at, command.key) == null -> TvPanelReply(false, "没删掉，请稍后再试")
                else -> TvPanelReply(true, "已删除「${queue[at].title}」")
            }
        }
        is TvQueueCommand.Play -> {
            val at = queue.indexOfFirst { it.key == command.key }
            when {
                at < 0 -> TvPanelReply(false, "这首已经不在播放队列里")
                command.key == currentKey -> {
                    if (!state.playing) actions.transport("play")
                    TvPanelReply(true, null)
                }
                else -> {
                    actions.playQueueIndex(at)
                    TvPanelReply(true, "正在播放「${queue[at].title}」")
                }
            }
        }
        is TvQueueCommand.Control -> {
            when (command.action) {
                "previous" -> actions.transport("previous")
                "toggle" -> actions.transport("play")
                "next" -> actions.transport("next")
            }
            TvPanelReply(true, null)
        }
    }
}
