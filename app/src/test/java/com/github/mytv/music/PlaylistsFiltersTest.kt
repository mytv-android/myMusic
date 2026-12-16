package com.github.mytv.music

import com.github.mytv.music.data.PlaylistCategory
import com.github.mytv.music.ui.playlists.categoryGroups
import com.github.mytv.music.ui.playlists.visibleCategories
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistsFiltersTest {
    private fun category(id: String, group: String, name: String = id) =
        PlaylistCategory(id = id, name = name, group = group)

    @Test
    fun groupsKeepOrderAndDropBlankAndDuplicate() {
        val groups = categoryGroups(
            listOf(
                category("1", "流行"),
                category("2", ""),
                category("3", "摇滚"),
                category("4", "流行"),
                category("5", "全部"),
            ),
        )

        assertEquals(listOf("全部", "流行", "摇滚"), groups)
    }

    @Test
    fun allGroupIncludesUngroupedCategories() {
        val categories = listOf(category("1", "流行"), category("2", ""), category("3", "摇滚"))

        assertEquals(listOf("1", "2", "3"), visibleCategories(categories, "全部").map { it.id })
        assertEquals(listOf("1", "2"), visibleCategories(categories, "流行").map { it.id })
    }

    @Test
    fun blankIdAggregateCategoryIsDropped() {
        // 各平台（如网易）会在分类列表开头塞 id 为空的“全部”聚合项，界面有自己的固定“全部” chip，不能再重复渲染
        val categories = listOf(
            category("", "全部", "全部"),
            category("1", "流行"),
            category("2", "摇滚"),
        )

        assertEquals(listOf("1", "2"), visibleCategories(categories, "全部").map { it.id })
        assertEquals(listOf("1"), visibleCategories(categories, "流行").map { it.id })
    }
}
