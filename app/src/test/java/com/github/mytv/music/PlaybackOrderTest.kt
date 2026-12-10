package com.github.mytv.music

import com.github.mytv.music.aggregate.AggregationSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** 自动播放候选顺序：pinned → 已启用的来源平台 → 其余已启用平台；未启用的来源平台不参与。 */
class PlaybackOrderTest {
    private val settings = AggregationSettings(enabledProviders = listOf("netease", "qq", "kugou", "lx"))

    @Test
    fun originPlatformComesFirstWhenEnabled() {
        val order = settings.playbackOrder(listOf("qq", "netease", "kugou"), "kugou", null)
        assertEquals(listOf("kugou", "netease", "qq"), order)
    }

    @Test
    fun disabledOriginIsNotIncluded() {
        val order = settings.playbackOrder(listOf("apple", "netease", "qq"), "apple", null)
        assertEquals(listOf("netease", "qq"), order)
        assertFalse("apple" in order)
    }

    @Test
    fun pinnedPlatformIsAlwaysFirst() {
        val order = settings.playbackOrder(listOf("netease", "qq"), "qq", "kugou")
        assertEquals(listOf("kugou", "qq", "netease"), order)
    }

    @Test
    fun enabledRelativeOrderIsKept() {
        val order = settings.playbackOrder(listOf("lx", "kugou", "qq", "netease"), null, null)
        assertEquals(listOf("netease", "qq", "kugou", "lx"), order)
    }

    @Test
    fun disabledPlatformsAreNotBroughtBackByFallback() {
        // providerPriority 是默认顺序表，不能拿它把没启用的平台兜回自动播放
        val order = settings.playbackOrder(listOf("apple"), null, null)
        assertEquals(emptyList<String>(), order)
    }

    @Test
    fun orderedAttemptsPutTheOriginFirstAndKeepEnabledOrder() {
        val settings = AggregationSettings(enabledProviders = listOf("kuwo", "lx", "soda", "apple"))
        // 来源平台插队，其余按启用顺序；没有对应歌曲的平台也在列表里，由调用方补配
        assertEquals(listOf("soda", "kuwo", "lx", "apple"), settings.orderedAttempts("soda"))
        assertEquals(listOf("kuwo", "lx", "soda", "apple"), settings.orderedAttempts("kuwo"))
        // 来源平台没启用：不参与，启用顺序原样
        assertEquals(listOf("kuwo", "lx", "soda", "apple"), settings.orderedAttempts("netease"))
    }
}
