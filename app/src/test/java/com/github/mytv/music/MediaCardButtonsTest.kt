package com.github.mytv.music

import androidx.media3.session.CommandButton
import com.github.mytv.music.aggregate.TrackMatcher
import com.github.mytv.music.data.Song
import com.github.mytv.music.playback.applyMediaCardFavorite
import com.github.mytv.music.playback.applyMediaCardLyrics
import com.github.mytv.music.playback.applyMediaCardLyricsCommand
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.flow.MutableStateFlow
import com.github.mytv.music.playback.mediaCardButtonSpecs
import com.github.mytv.music.playback.mediaCardFavoriteAction
import com.github.mytv.music.playback.mediaCardLyricsState
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.mediaCardFavoriteSong
import com.github.mytv.music.ui.favoriteSourceSong
import com.github.mytv.music.ui.isFavoriteForCurrentPlayback
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaCardButtonsTest {
    @Test
    fun favoriteAndLyricsStatesUseExpectedIconsAndLabels() {
        val off = mediaCardButtonSpecs(favorite = false, floatingLyrics = false)
        val on = mediaCardButtonSpecs(favorite = true, floatingLyrics = true)
        val locked = mediaCardButtonSpecs(favorite = true, floatingLyrics = true, floatingLyricsLocked = true)

        assertEquals("收藏", off[0].label)
        assertEquals("已收藏", on[0].label)
        assertEquals("桌面歌词", off[1].label)
        assertEquals("关闭桌面歌词", on[1].label)
        assertEquals("解锁桌面歌词", locked[1].label)
        // OVERFLOW 按偏好顺序追加；系统上一首、播放/暂停、下一首仍由播放器命令提供。
        assertEquals(listOf(CommandButton.SLOT_OVERFLOW, CommandButton.SLOT_OVERFLOW), off.map { it.slot })
        assertEquals(R.drawable.ic_w_fav_outline, off[0].iconRes)
        assertEquals(R.drawable.ic_w_fav, on[0].iconRes)
        assertEquals(CommandButton.ICON_SUBTITLES_OFF, off[1].icon)
        assertEquals(CommandButton.ICON_SUBTITLES, on[1].icon)
        // 锁定态换锁图标，普通开关仍用系统字幕图标。
        assertEquals(0, off[1].iconRes)
        assertEquals(0, on[1].iconRes)
        assertEquals(R.drawable.ic_w_lock, locked[1].iconRes)
    }

    @Test
    fun addingThenRemovingAFavoriteBothSucceed() = runTest {
        val favorites = mutableSetOf<String>()
        val action = requireNotNull(mediaCardFavoriteAction("track-a"))
        suspend fun click() = applyMediaCardFavorite(action, "track-a") { id ->
            // 模拟事务返回的变更记录，分别表示加收藏与取消收藏。
            if (favorites.add(id)) "added" else "removed".also { favorites.remove(id) }
        }

        assertTrue(click())
        assertEquals(setOf("track-a"), favorites)
        assertTrue(click())
        assertTrue(favorites.isEmpty())
        assertFalse(applyMediaCardFavorite(action, "track-a") { null })
    }

    @Test
    fun staleFavoriteClickNeverWritesTheNewTrack() = runTest {
        val staleAction = requireNotNull(mediaCardFavoriteAction("track-a"))
        assertFalse(applyMediaCardFavorite(staleAction, "track-b") { error("切歌后不得写入") })
        assertFalse(applyMediaCardFavorite(staleAction, null) { error("无当前歌曲不得写入") })
        assertFalse(applyMediaCardFavorite("mymusic.favorite", "track-a") { error("缺少曲目不得写入") })
        assertEquals(null, mediaCardFavoriteAction(""))
        assertTrue(applyMediaCardFavorite(requireNotNull(mediaCardFavoriteAction("track-b")), "track-b") { id ->
            assertEquals("track-b", id)
            Unit
        })
    }

    @Test
    fun aResolvedTrackUsesItsOriginalSourceForTheFavorite() {
        val original = Song(id = "n1", source = "netease")
        val playing = Song(id = "q1", source = "qq")
        val queue = MusicUiState(
            queue = listOf(playing),
            canonicalQueue = listOf(TrackMatcher.singleSource(original, "网易云")),
        )

        // 换源播放时 current 是实际取流源，收藏仍写回歌曲原本所属的平台。
        assertEquals(original.key, mediaCardFavoriteSong(queue, playing.key)?.key)
        // 队列没有主来源信息时退回实际播放的歌曲。
        assertEquals(playing.key, mediaCardFavoriteSong(queue.copy(canonicalQueue = emptyList()), playing.key)?.key)
        assertEquals(null, mediaCardFavoriteSong(queue, "qq:q2"))
    }

    @Test
    fun playerDisplayAndMediaCardFavoriteUseTheSamePrimarySourceKey() {
        val original = Song(id = "n1", source = "netease")
        val playing = Song(id = "q1", source = "qq")
        val queue = MusicUiState(
            queue = listOf(playing),
            canonicalQueue = listOf(TrackMatcher.singleSource(original, "网易云")),
        )
        val playerFavoriteSong = favoriteSourceSong(playing, playing, original)
        val cardFavoriteSong = mediaCardFavoriteSong(queue, playing.key)
        val favorites = setOf(original.key)

        assertEquals(original.key, playerFavoriteSong.key)
        assertEquals(playerFavoriteSong.key, cardFavoriteSong?.key)
        assertTrue(isFavoriteForCurrentPlayback(playing, playing, original, favorites))
        // 非当前歌曲不做主来源替换，避免列表里的其他版本被误写成已收藏。
        assertFalse(isFavoriteForCurrentPlayback(Song(id = "q2", source = "qq"), playing, original, favorites))
    }

    @Test
    fun rejectedLyricsStartRollsBackToTheActualWindowEvenWithPermission() = runTest {
        val attached = MutableStateFlow(false)
        val writes = mutableListOf<Boolean>()
        // 原设置也可能已是开启，失败不能恢复这个不符合真实窗口的旧值。
        var enabled = true
        assertFalse(applyMediaCardLyrics(true, attached, { true }, {
            enabled = it
            writes += it
        }, { requested ->
            assertTrue(requested)
            assertTrue(enabled)
            false
        }))
        assertEquals(listOf(true, false), writes)
        assertEquals(attached.value, enabled)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun lyricsAttachTimeoutRollsBackEvenWithPermission() = runTest {
        val attached = MutableStateFlow(false)
        val writes = mutableListOf<Boolean>()
        val requests = mutableListOf<Boolean>()
        var enabled = false
        assertFalse(applyMediaCardLyrics(true, attached, { true }, {
            enabled = it
            writes += it
        }, { requested ->
            requests += requested
            assertTrue(enabled)
            true
        }))
        assertEquals(2_000L, testScheduler.currentTime)
        assertEquals(listOf(true, false), requests)
        assertEquals(listOf(true, false), writes)
        assertEquals(attached.value, enabled)
    }

    @Test
    fun lyricsStopTimeoutRestoresTheStillAttachedState() = runTest {
        val attached = MutableStateFlow(true)
        var enabled = true
        assertFalse(applyMediaCardLyrics(false, attached, { true }, { enabled = it }, { true }))
        assertEquals(attached.value, enabled)
    }

    @Test
    fun deniedLyricsPermissionReconcilesWithoutStartingTheService() = runTest {
        val attached = MutableStateFlow(false)
        var enabled = true
        assertFalse(applyMediaCardLyrics(true, attached, { false }, { enabled = it }, {
            error("无权限不得启动服务")
        }))
        assertFalse(enabled)
    }

    @Test
    fun revokedPermissionReconcilesAnAlreadyAttachedWindow() = runTest {
        val attached = MutableStateFlow(true)
        var enabled = true
        assertFalse(applyMediaCardLyrics(false, attached, { false }, { enabled = it }, {
            assertFalse(it)
            true
        }))
        assertFalse(enabled)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun permissionRevokedWhileWaitingRollsBackAfterWindowAttaches() = runTest {
        val attached = MutableStateFlow(false)
        var enabled = false
        var hasPermission = true
        assertFalse(applyMediaCardLyrics(true, attached, { hasPermission }, { enabled = it }, {
            attached.value = true
            hasPermission = false
            true
        }))
        assertTrue(attached.value)
        assertFalse(enabled)
    }

    @Test
    fun lyricsCommandEntryOnlyRejectsInactiveSessionsAndTelevision() = runTest {
        var calls = 0
        assertFalse(applyMediaCardLyricsCommand(false, false) { calls++; true })
        assertFalse(applyMediaCardLyricsCommand(true, true) { calls++; true })
        assertEquals(0, calls)
        assertTrue(applyMediaCardLyricsCommand(true, false) {
            calls++ // 即使当前权限被撤销，活动会话仍进入统一状态回写。
            true
        })
        assertEquals(1, calls)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun cancelledLyricsCommandStillRollsBackTheSetting() = runTest {
        val attached = MutableStateFlow(false)
        var enabled = false
        val command = launch {
            applyMediaCardLyrics(true, attached, { true }, { enabled = it }, { true })
        }
        runCurrent()
        assertTrue(enabled)
        command.cancelAndJoin()
        assertEquals(attached.value, enabled)
    }

    @Test
    fun successfulLyricsCommandsKeepTheConfirmedWindowState() = runTest {
        val attached = MutableStateFlow(false)
        var enabled = false
        for (value in listOf(true, false)) {
            assertTrue(applyMediaCardLyrics(value, attached, { true }, { enabled = it }, {
                attached.value = it
                true
            }))
            assertEquals(value, enabled)
            assertEquals(attached.value, enabled)
        }
    }

    @Test
    fun lyricsCanOnlyShowAsOnWithAnAttachedAndAllowedWindow() {
        assertTrue(mediaCardLyricsState(attached = true, hasPermission = true, television = false))
        assertFalse(mediaCardLyricsState(attached = false, hasPermission = true, television = false))
        assertFalse(mediaCardLyricsState(attached = true, hasPermission = false, television = false))
        assertFalse(mediaCardLyricsState(attached = true, hasPermission = true, television = true))
    }
}
