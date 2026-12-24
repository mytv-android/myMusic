package com.github.mytv.music.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 搜索页返回键的去向：详见 [searchBackTarget]。 */
class SearchBackTargetTest {
    @Test
    fun `电视在结果上先退到搜索首页，再按一次才轮到退出框`() {
        assertEquals(SearchBackTarget.Home, searchBackTarget(isTv = true, landing = false, editing = false, leftResults = false))
        assertNull(searchBackTarget(isTv = true, landing = false, editing = true, leftResults = true))
    }

    @Test
    fun `点搜索词进来改字时返回结果`() {
        assertEquals(SearchBackTarget.Results, searchBackTarget(isTv = true, landing = false, editing = true, leftResults = false))
        assertEquals(SearchBackTarget.Results, searchBackTarget(isTv = false, landing = false, editing = true, leftResults = false))
    }

    @Test
    fun `没搜过或手机在结果上时搜索页不接返回键`() {
        assertNull(searchBackTarget(isTv = true, landing = true, editing = false, leftResults = false))
        assertNull(searchBackTarget(isTv = false, landing = false, editing = false, leftResults = false))
    }
}
