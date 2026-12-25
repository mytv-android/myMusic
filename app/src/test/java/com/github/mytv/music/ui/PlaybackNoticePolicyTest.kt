package com.github.mytv.music.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackNoticePolicyTest {
    @Test
    fun `successful automatic source resolution is silent`() {
        assertEquals("", resolvedPlaybackNotice())
    }

    @Test
    fun `preview limitation remains visible`() {
        assertEquals("当前为试听片段", resolvedPlaybackNotice(isPreview = true))
    }

    @Test
    fun `unplayable skipped track remains visible beside preview`() {
        assertEquals(
            "已跳过《旧歌》：暂无可用播放源；当前为试听片段",
            resolvedPlaybackNotice(skipped = "已跳过《旧歌》：暂无可用播放源", isPreview = true),
        )
    }

    @Test
    fun `explicitly selected source fallback remains visible`() {
        assertEquals(
            "所选平台不可用，已切换到QQ 音乐",
            resolvedPlaybackNotice(selectedSourceFallback = "所选平台不可用，已切换到QQ 音乐"),
        )
    }

    @Test
    fun `blank optional messages do not leave separators`() {
        assertEquals("", resolvedPlaybackNotice(skipped = " ", selectedSourceFallback = ""))
    }
}
