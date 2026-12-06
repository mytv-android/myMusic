package com.github.mytv.music

import androidx.compose.ui.geometry.Rect
import com.github.mytv.music.ui.player.TvDp
import com.github.mytv.music.ui.player.bookLeftPage
import com.github.mytv.music.ui.player.focusColumnFits
import com.github.mytv.music.ui.player.stage.CoverColumnStyle
import com.github.mytv.music.ui.player.stage.coverColumn
import com.github.mytv.music.ui.player.stage.coverColumnFits
import com.github.mytv.music.ui.player.stage.coverColumnMetaWidth
import com.github.mytv.music.ui.player.tvStageFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 全屏歌词的封面一栏、书本姿态左页（按 1dp = 1px 计算）。 */
class StageCoverColumnTest {

    // 电视 960×540：开时钟、细进度贴底时的文字区
    private val tvSafe = Rect(72f, 104f, 888f, 508f)
    private val tvArea = Rect(0f, 104f, 960f, 508f)

    @Test
    fun tvClassicCoverSitsOnTheVinylLine() {
        val col = coverColumn(CoverColumnStyle.Centered, tvSafe, tvArea, metaHeight = 64f, dp = 1f, tv = true)
        assertEquals(288f, col.cover.width, 0.01f)
        assertEquals(col.cover.width, col.cover.height, 0.01f)
        // 圆心在屏宽 25%，和黑胶同一条线
        assertEquals(240f, col.cover.center.x, 0.01f)
        // 封面加歌名一整块在文字区里竖向居中
        val block = 288f + 16f + 64f
        assertEquals(104f + (404f - block) / 2f, col.cover.top, 0.01f)
        // 歌名歌手居中：整栏（左半屏）宽
        assertEquals(0f, col.metaX, 0.01f)
        assertEquals(480f, col.metaWidth, 0.01f)
        assertEquals(col.cover.bottom + 16f, col.metaY, 0.01f)
        // 歌词从屏幕中线右边 24 起
        assertEquals(504f, col.text.left, 0.01f)
        assertEquals(888f, col.text.right, 0.01f)
        assertEquals(tvSafe.top, col.text.top, 0.01f)
    }

    @Test
    fun rushColumnTakesThirtyPercentOfTheStage() {
        val col = coverColumn(CoverColumnStyle.Rush, tvSafe, tvArea, metaHeight = 56f, dp = 1f, tv = true)
        // 栏从文字区左边（72）起、宽 288，封面占栏宽 80%
        assertEquals(288f * 0.8f, col.cover.width, 0.01f)
        assertEquals(72f + 144f, col.cover.center.x, 0.01f)
        // 歌名歌手和封面左边对齐、同宽
        assertEquals(col.cover.left, col.metaX, 0.01f)
        assertEquals(col.cover.width, col.metaWidth, 0.01f)
        assertEquals(72f + 288f + 24f, col.text.left, 0.01f)
        // 动画面板（400dp）盖住右边时栏跟着可用区收窄，歌词不被挤成一列
        val panel = coverColumn(CoverColumnStyle.Rush, tvSafe.copy(right = 560f), tvArea.copy(right = 560f), metaHeight = 56f, dp = 1f, tv = true)
        assertEquals(72f + 168f + 24f, panel.text.left, 0.01f)
        assertEquals(168f * 0.8f, panel.cover.width, 0.01f)
    }

    @Test
    fun dockedColumnIsFortyPercentOfTheLyricsArea() {
        // 平板专注歌词：文字区 x 180、宽 1000、高 680
        val safe = Rect(180f, 80f, 1180f, 760f)
        val area = safe.copy(left = 120f)
        val col = coverColumn(CoverColumnStyle.Apple, safe, area, metaHeight = 56f, dp = 1f, tv = false)
        // 栏宽 400，封面 min(400 − 48, 340, 680 × 60%) = 340
        assertEquals(340f, col.cover.width, 0.01f)
        assertEquals(180f + 200f, col.cover.center.x, 0.01f)
        assertEquals(180f + 400f + 24f, col.text.left, 0.01f)
        assertEquals(1180f, col.text.right, 0.01f)
        // 矮的横屏手机：封面不过文字区高的 60%
        val low = Rect(140f, 60f, 760f, 330f)
        val short = coverColumn(CoverColumnStyle.Centered, low, low, metaHeight = 48f, dp = 1f, tv = false)
        assertEquals(270f * 0.6f, short.cover.width, 0.01f)
        assertTrue(short.metaY + 48f <= low.bottom + 0.01f)
    }

    @Test
    fun foldWithThePanelOpenDropsTheColumn() {
        // Fold 内屏 841×701dp：没开面板时封面一栏右边的歌词够宽
        assertTrue(focusColumnFits(CoverColumnStyle.Centered, 841, 701, 1f, dockHeight = 400, headerHeight = 24, panel = 0f))
        // 动画面板（约 452dp）盖住右边：栏右边只剩三四个字宽，收起这一栏
        assertFalse(focusColumnFits(CoverColumnStyle.Centered, 841, 701, 1f, dockHeight = 400, headerHeight = 24, panel = 452f))
        // 1280 宽的平板开着 460dp 的面板仍然放得下
        assertTrue(focusColumnFits(CoverColumnStyle.Apple, 1280, 800, 1f, dockHeight = 400, headerHeight = 24, panel = 460f))
        val wide = Rect(24f, 0f, 817f, 1f)
        assertTrue(coverColumnFits(CoverColumnStyle.Centered, wide, wide, 1f, tv = false, short = true))
        val squeezed = wide.copy(right = 841f - 452f)
        assertFalse(coverColumnFits(CoverColumnStyle.Centered, squeezed, squeezed, 1f, tv = false, short = true))
    }

    @Test
    fun tabletopColumnIsNarrowerAndUsesTheFullHeight() {
        val safe = Rect(24f, 32f, 677f, 300f)
        val col = coverColumn(CoverColumnStyle.Centered, safe, safe, metaHeight = 50f, dp = 1f, tv = false, short = true)
        val colWidth = 653f * 0.36f
        // 封面 = min(栏宽 − 24, 高 − 10 − 歌名)
        assertEquals(minOf(colWidth - 24f, 268f - 10f - 50f), col.cover.width, 0.01f)
        assertEquals(24f + colWidth + 16f, col.text.left, 0.01f)
    }

    @Test
    fun coverShrinksBeforeTheTitleLeavesTheTextArea() {
        val tight = Rect(72f, 104f, 888f, 300f)
        val col = coverColumn(CoverColumnStyle.Centered, tight, tight.copy(left = 0f, right = 960f), metaHeight = 64f, dp = 1f, tv = true)
        assertEquals(196f - 16f - 64f, col.cover.width, 0.01f)
        assertEquals(tight.top, col.cover.top, 0.01f)
        assertEquals(tight.bottom, col.metaY + 64f, 0.01f)
    }

    @Test
    fun metaWidthMatchesTheFinalColumnForCenteredStyles() {
        val width = coverColumnMetaWidth(CoverColumnStyle.Centered, tvSafe, tvArea, 1f, tv = true)
        assertEquals(480f, width, 0.01f)
    }

    @Test
    fun bookLeftPageStacksCoverTitleAndControls() {
        // Fold 书本姿态：左页 404 宽，窗口高 701，控件 56 高、歌名歌手 60 高
        val page = bookLeftPage(404f, 701f, 1f, metaHeight = 60f, controlsHeight = 56f, disc = false)
        assertEquals(701f - 28f - 56f, page.controlsY, 0.01f)
        // 封面最大 280、左右各留 48
        assertEquals(280f, page.cover.width, 0.01f)
        assertEquals(202f, page.cover.center.x, 0.01f)
        assertEquals(page.cover.bottom + 22f, page.metaY, 0.01f)
        assertTrue(page.metaY + 60f <= page.controlsY - 24f + 0.01f)
        assertNull(page.slot)
    }

    @Test
    fun bookLeftPageGivesTheVinylRoomForItsArm() {
        val page = bookLeftPage(404f, 701f, 1f, metaHeight = 60f, controlsHeight = 56f, disc = true)
        val slot = page.slot!!
        assertEquals(300f, page.cover.width, 0.01f)
        // 唱片上面再让出唱臂支点那 12.5%
        assertEquals(page.cover.top - 0.125f * 300f, slot.top, 0.01f)
        assertEquals(page.cover.bottom, slot.bottom, 0.01f)
        assertTrue(slot.top >= 24f - 0.01f)
    }

    @Test
    fun flushProgressGivesClassicLyricsTwentyFourMore() {
        val dockTop = 540f - TvDp.DockBottom - 112f
        val floating = tvStageFrame(960f, 540f, dockTop, 32f, clock = true, unit = 1f)
        val flush = tvStageFrame(960f, 540f, dockTop, 32f, clock = true, unit = 1f, flush = true)
        assertEquals(24f, flush.lyricsBottom(1f) - floating.lyricsBottom(1f), 0.01f)
        assertEquals(floating.lyricsBottom(0f), flush.lyricsBottom(0f), 0.01f)
        assertEquals(24f, TvDp.StageBottom - TvDp.StageBottomFlush, 0.01f)
    }
}
