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
    fun providersAheadOfOriginFollowEnabledOrder() {
        val settings = AggregationSettings(enabledProviders = listOf("kuwo", "lx", "soda", "apple"))
        // 来源是汽水：酷我、洛雪排在它前面，要先补配试播
        assertEquals(listOf("kuwo", "lx"), settings.providersAheadOf("soda"))
        // 来源已经排第一：没有平台需要提前
        assertEquals(emptyList<String>(), settings.providersAheadOf("kuwo"))
        // 来源停用/不在启用列表：整份启用顺序都在它前面
        assertEquals(listOf("kuwo", "lx", "soda", "apple"), settings.providersAheadOf("netease"))
    }
}
