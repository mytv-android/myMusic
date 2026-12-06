package com.github.mytv.music

import com.github.mytv.music.data.ListeningMode
import com.github.mytv.music.data.PlaylistCategory
import com.github.mytv.music.ui.playlists.ProviderCategories
import com.github.mytv.music.ui.playlists.aggregateCategories
import com.github.mytv.music.ui.playlists.categoryCountLabel
import com.github.mytv.music.ui.playlists.listeningModesForSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossSourcePlaylistsTest {
    private fun category(id: String, name: String, group: String, source: String, count: Int? = null) =
        PlaylistCategory(id = id, name = name, group = group, source = source, count = count)

    private fun source(providerId: String, name: String, vararg categories: PlaylistCategory) =
        ProviderCategories(providerId = providerId, providerName = name, categories = categories.toList())

    @Test
    fun sameGroupAndNameKeepsEachPlatformBranchAndCategoryId() {
        val merged = aggregateCategories(
            listOf(
                source("netease", "网易云音乐", category("流行", "流行", "曲风", "netease", count = 120)),
                source("qq", "QQ音乐", category("26", "流行", "曲风", "qq")),
            ),
        )

        assertEquals(1, merged.size)
        val branches = merged.single().branches
        assertEquals(listOf("netease", "qq"), branches.map { it.providerId })
        assertEquals(listOf("流行", "26"), branches.map { it.categoryId })
        assertEquals("流行", merged.single().name)
        assertEquals("曲风", merged.single().group)
    }

    @Test
    fun sameNameInDifferentGroupsIsNotMerged() {
        val merged = aggregateCategories(
            listOf(
                source("netease", "网易云音乐", category("1", "流行", "曲风", "netease")),
                source("qq", "QQ音乐", category("2", "流行", "场景", "qq")),
            ),
        )

        assertEquals(2, merged.size)
        assertEquals(listOf("曲风", "场景"), merged.map { it.group })
        assertTrue(merged.all { it.branches.size == 1 })
    }

    @Test
    fun sameNameInDifferentLanguagesIsNotMerged() {
        // 名称严格匹配：英文和中文不自动视为同义，避免把不同分类硬合并
        val merged = aggregateCategories(
            listOf(
                source("netease", "网易云音乐", category("1", "流行", "曲风", "netease")),
                source("spotify", "Spotify", category("pop", "Pop", "曲风", "spotify")),
            ),
        )

        assertEquals(2, merged.size)
    }

    @Test
    fun confirmedGroupAliasMergesStyleIntoGenre() {
        val merged = aggregateCategories(
            listOf(
                source("netease", "网易云音乐", category("1", "流行", "曲风", "netease")),
                source("other", "其他平台", category("2", "流行", "风格", "other")),
            ),
        )

        assertEquals(1, merged.size)
        assertEquals("曲风", merged.single().group)
        assertEquals(listOf("netease", "other"), merged.single().branches.map { it.providerId })
    }

    @Test
    fun missingCountStaysUnknownAndNeverBecomesZero() {
        val merged = aggregateCategories(
            listOf(
                source("netease", "网易云音乐", category("1", "流行", "曲风", "netease", count = 120)),
                source("qq", "QQ音乐", category("2", "流行", "曲风", "qq")),
            ),
        )

        val branches = merged.single().branches
        assertEquals(120, branches.first { it.providerId == "netease" }.count)
        assertNull(branches.first { it.providerId == "qq" }.count)
        assertNull(categoryCountLabel(branches.first { it.providerId == "qq" }.count))
        assertEquals("共 120 个歌单", categoryCountLabel(branches.first { it.providerId == "netease" }.count))
    }

    @Test
    fun allSourceIncludesEveryBranchWhileSingleSourceKeepsOnlyItsOwn() {
        val netease = source("netease", "网易云音乐", category("1", "流行", "曲风", "netease"))
        val qq = source("qq", "QQ音乐", category("2", "流行", "曲风", "qq"))

        val all = aggregateCategories(listOf(netease, qq))
        val single = aggregateCategories(listOf(netease))

        assertEquals(listOf("netease", "qq"), all.single().branches.map { it.providerId })
        assertEquals(listOf("netease"), single.single().branches.map { it.providerId })
    }

    @Test
    fun sameModeNameKeepsEachPlatformAsItsOwnSource() {
        val netease = listeningModesForSource(
            providerId = "netease",
            providerName = "网易云音乐",
            modes = listOf(ListeningMode(id = "fm:DEFAULT", name = "默认模式")),
        )
        val qq = listeningModesForSource(
            providerId = "qq",
            providerName = "QQ音乐",
            modes = listOf(ListeningMode(id = "radio:1", name = "默认模式")),
        )

        assertEquals("netease", netease.modes.single().source)
        assertEquals("qq", qq.modes.single().source)
        // 同名不等于是同一个入口，两个来源各自保留自己的 id
        assertEquals("fm:DEFAULT", netease.modes.single().id)
        assertEquals("radio:1", qq.modes.single().id)
    }
}
