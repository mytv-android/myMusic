package com.github.mytv.music.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AiClassifyTextTest {
    private val playlist = "通勤"

    @Test
    fun prefixesResolvedPlatformName() {
        // 云歌单属于某个平台：提示里要能看出是哪个平台的收藏
        assertEquals(
            "AI 已归入「网易云音乐 · 通勤」",
            aiClassifiedText(playlist, source = "netease", platformName = "网易云音乐"),
        )
    }

    @Test
    fun localSongKeepsLocalLabel() {
        assertEquals(
            "AI 已归入「本地 · 通勤」",
            aiClassifiedText(playlist, source = "local", platformName = "本地"),
        )
    }

    @Test
    fun unknownSourceFallsBackWithoutPlatform() {
        // 没命中映射时 providerName 会原样返回 id，这种内部 id 不该出现在提示里
        assertEquals("AI 已归入「通勤」", aiClassifiedText(playlist, source = "custom", platformName = "custom"))
        assertEquals("AI 已归入「通勤」", aiClassifiedText(playlist, source = "", platformName = ""))
    }
}
