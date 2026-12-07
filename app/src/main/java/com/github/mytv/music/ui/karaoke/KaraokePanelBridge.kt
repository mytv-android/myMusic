package com.github.mytv.music.ui.karaoke

import com.github.mytv.music.data.Song
import com.github.mytv.music.data.sync.KaraokePanelCommand
import com.github.mytv.music.data.sync.KaraokePanelReply
import com.github.mytv.music.data.sync.KaraokePanelSnapshot
import com.github.mytv.music.data.sync.KaraokePanelSong
import com.github.mytv.music.data.sync.SyncSetupTheme
import com.github.mytv.music.playback.karaoke.Karaoke
import com.github.mytv.music.playback.karaoke.KaraokeState
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicUiState

private fun Song.panel() = KaraokePanelSong(key, title, artist, KaraokeRequests.by(key))

/** 点歌台每次拉状态时现拼：正在唱、已点（当前之后的队列）、唱过，加上原唱 / 伴奏和升降调。 */
internal fun panelSnapshot(
    device: String,
    theme: SyncSetupTheme,
    state: MusicUiState,
    positionMs: Long,
    karaoke: KaraokeState,
): KaraokePanelSnapshot {
    val current = state.current
    val index = state.queue.indexOfFirst { it.key == current?.key }
    val upcoming = if (index >= 0) state.queue.drop(index + 1) else emptyList()
    return KaraokePanelSnapshot(
        device = device,
        theme = theme,
        current = current?.panel(),
        playing = state.playing,
        positionMs = positionMs.coerceAtLeast(0L),
        durationMs = state.duration.coerceAtLeast(0L),
        vocal = if (karaoke.enabled) karaoke.effectivePercent else Karaoke.PRESET_ORIGINAL,
        key = karaoke.keyShift,
        queue = upcoming.map { it.panel() },
        sung = KaraokeRequests.sung().map { it.panel() },
    )
}

/** 在主线程执行手机点歌台的一条操作。 */
internal fun runPanelCommand(
    command: KaraokePanelCommand,
    state: MusicUiState,
    karaoke: KaraokeState,
    controls: StageControls,
    actions: MusicActions,
): KaraokePanelReply {
    val current = state.current?.key
    return when (command) {
        is KaraokePanelCommand.Order -> {
            val track = command.track
            if (track != null) {
                val keys = track.sources.map { it.song.key }
                // 已经在队列里的不改点歌人
                if (state.queue.none { it.key in keys }) KaraokeRequests.noteOrder(keys, command.by)
                KaraokePanelReply(true, actions.orderTrack(track, command.top))
            } else {
                val song = state.queue.firstOrNull { it.key == command.key }
                    ?: KaraokeRequests.sung().firstOrNull { it.key == command.key }
                    ?: return KaraokePanelReply(false, "这首歌找不到了，请重新搜索")
                if (state.queue.none { it.key == song.key }) KaraokeRequests.noteOrder(listOf(song.key), command.by)
                KaraokePanelReply(true, actions.orderSong(song, command.top))
            }
        }
        is KaraokePanelCommand.Top -> {
            val at = state.queue.indexOfFirst { it.key == command.key }
            when {
                at < 0 -> KaraokePanelReply(false, "这首已经不在已点里")
                command.key == current -> KaraokePanelReply(false, "这首正在唱")
                else -> {
                    actions.moveQueueItemNext(at, command.key)
                    KaraokePanelReply(true, "「${state.queue[at].title}」顶到下一首")
                }
            }
        }
        is KaraokePanelCommand.Remove -> {
            val at = state.queue.indexOfFirst { it.key == command.key }
            when {
                at < 0 -> KaraokePanelReply(true, null)
                command.key == current -> KaraokePanelReply(false, "正在唱的歌不能删，切歌就行")
                actions.removeQueueIndex(at, command.key) == null -> KaraokePanelReply(false, "没删掉，请稍后再试")
                else -> KaraokePanelReply(true, "已删除「${state.queue[at].title}」")
            }
        }
        is KaraokePanelCommand.Vocal -> {
            if (!karaoke.enabled) Karaoke.setEnabled(true)
            Karaoke.setVocalPercent(command.percent)
            KaraokePanelReply(true, null)
        }
        is KaraokePanelCommand.Key -> {
            Karaoke.setKey(command.shift)
            KaraokePanelReply(true, null)
        }
        is KaraokePanelCommand.Control -> {
            when (command.action) {
                "replay" -> controls.onRestart()
                "toggle" -> controls.onPlayPause()
                "next" -> controls.onNext()
            }
            KaraokePanelReply(true, null)
        }
    }
}
