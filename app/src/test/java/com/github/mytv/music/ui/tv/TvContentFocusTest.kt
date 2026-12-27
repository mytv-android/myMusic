package com.github.mytv.music.ui.tv

import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

/** 坐标取自 1080p 电视设置页：左栏 x 232–784，右栏 x 832–1824。 */
class TvContentFocusTest {
    private val left = Rect(232f, 456f, 784f, 584f)
    private val above = Rect(832f, 300f, 1824f, 428f)
    private val same = Rect(832f, 460f, 1824f, 588f)
    private val below = Rect(832f, 592f, 1824f, 720f)

    @Test
    fun rowThatMovedIntoTheGapComesFirst() {
        val lost = Rect(832f, 460f, 1824f, 588f)
        assertEquals(listOf(2, 3, 1), nearestTo(lost, listOf(left, above, same, below)))
    }

    @Test
    fun buttonInsideARowFallsBackToThatRow() {
        // 「取消下载」没了，换回整行的「下载」
        val lost = Rect(1704f, 484f, 1784f, 564f)
        assertEquals(2, nearestTo(lost, listOf(left, above, same, below)).first())
    }

    @Test
    fun equallyFarPrefersBelow() {
        val lost = Rect(832f, 432f, 994f, 588f)
        assertEquals(listOf(1, 0), nearestTo(lost, listOf(above, below)))
    }

    @Test
    fun neverJumpsToAnotherColumn() {
        val lost = Rect(832f, 460f, 1824f, 588f)
        assertEquals(emptyList<Int>(), nearestTo(lost, listOf(left)))
    }

    @Test
    fun directionKeysLeaveTheParkedSpot() {
        val from = Rect(832f, 460f, 994f, 540f)
        val all = listOf(left, above, below)
        assertEquals(2, toward(FocusDirection.Down, from, all).first())
        assertEquals(1, toward(FocusDirection.Up, from, all).first())
        assertEquals(listOf(0), toward(FocusDirection.Left, from, listOf(left)))
        assertEquals(emptyList<Int>(), toward(FocusDirection.Right, Rect(832f, 460f, 1824f, 588f), all))
    }

    @Test
    fun pageStartReachesTheFirstItem() {
        val all = listOf(below, above, left)
        assertEquals(1, toward(FocusDirection.Down, Rect(0f, 0f, 1f, 1f), listOf(below, above)).first())
        assertEquals(3, toward(FocusDirection.Right, Rect(0f, 0f, 1f, 1f), all).size)
    }
}
