package com.github.mytv.music.ui.player.share

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 二维码位置：不出卡片、默认右下、压字时挪到最近的留白。纯几何，不依赖 Android 运行环境。 */
class ShareQrPositionTest {

    private val card = IntSize(720, 960)
    private val qr = SHARE_QR_SIZE

    private fun free(position: Offset, texts: List<Rect>): Boolean {
        val rect = Rect(position.x, position.y, position.x + qr, position.y + qr)
        return texts.none { rect.overlaps(it) }
    }

    @Test
    fun `clamp keeps the code inside the card`() {
        val topLeft = clampQrPosition(Offset(-100f, -100f), card)
        assertTrue(topLeft.x >= SHARE_QR_EDGE && topLeft.y >= SHARE_QR_EDGE)
        val bottomRight = clampQrPosition(Offset(9999f, 9999f), card)
        assertTrue(bottomRight.x + qr <= card.width - SHARE_QR_EDGE + 0.5f)
        assertTrue(bottomRight.y + qr <= card.height - SHARE_QR_EDGE + 0.5f)
    }

    @Test
    fun `default position sits at the bottom right`() {
        val default = defaultQrPosition(card)
        assertEquals(720f - qr - 24f, default.x)
        assertEquals(960f - qr - 24f, default.y)
    }

    @Test
    fun `free position is kept as is`() {
        val desired = Offset(100f, 100f)
        val texts = listOf(Rect(0f, 600f, 720f, 700f))
        assertEquals(desired, resolveQrPosition(desired, card, texts))
    }

    @Test
    fun `code on top of lyrics moves to the nearest free spot`() {
        val lyrics = listOf(Rect(60f, 400f, 660f, 500f))
        val desired = Offset(200f, 420f)
        val resolved = resolveQrPosition(desired, card, lyrics)
        assertTrue(free(resolved, lyrics))
        // 最近的留白应该在歌词上方或下方，而不是被扫到卡片另一头
        assertTrue(resolved.y + qr <= 400f + 0.5f || resolved.y >= 500f - 0.5f)
    }

    @Test
    fun `when the whole card is text the default corner is used and stays inside`() {
        val covered = listOf(Rect(0f, 0f, 720f, 960f))
        val resolved = resolveQrPosition(Offset(10f, 10f), card, covered)
        assertEquals(defaultQrPosition(card), resolved)
        assertTrue(resolved.x + qr <= card.width && resolved.y + qr <= card.height)
    }

    @Test
    fun `empty card size never throws`() {
        val zero = IntSize.Zero
        assertEquals(Offset.Zero, defaultQrPosition(zero))
        assertEquals(Offset(12f, 34f), clampQrPosition(Offset(12f, 34f), zero))
        // 尺寸未知时不做网格搜索，直接返回夹过的目标
        assertFalse(resolveQrPosition(Offset(5f, 5f), zero, listOf(Rect(0f, 0f, 10f, 10f))).x < 0f)
    }

    // 文字范围换算：预览可能被缩放到任意比例，屏幕范围要按卡片自身的缩放比换回本地坐标

    @Test
    fun `preview at 100 percent keeps text bounds unchanged`() {
        val card = Rect(0f, 0f, 720f, 960f)
        val node = Rect(60f, 400f, 660f, 500f)
        assertEquals(node, cardLocalRect(card, node, SHARE_CARD_WIDTH.toFloat()))
    }

    @Test
    fun `zoomed out preview divides screen sizes back to card pixels`() {
        // 卡片宽 360 屏幕像素 = 本地 720 的一半
        val card = Rect(0f, 0f, 360f, 480f)
        val node = Rect(30f, 200f, 330f, 250f)
        assertEquals(Rect(60f, 400f, 660f, 500f), cardLocalRect(card, node, SHARE_CARD_WIDTH.toFloat()))
    }

    @Test
    fun `zoomed in preview divides screen sizes back to card pixels`() {
        // 卡片宽 1440 屏幕像素 = 本地 720 的两倍
        val card = Rect(0f, 0f, 1440f, 1920f)
        val node = Rect(120f, 800f, 1320f, 1000f)
        assertEquals(Rect(60f, 400f, 660f, 500f), cardLocalRect(card, node, SHARE_CARD_WIDTH.toFloat()))
    }

    @Test
    fun `panning both the card and the text cancels out`() {
        // 预览平移到 (100, 200) 后，根和文字一起位移，本地范围不变
        val card = Rect(100f, 200f, 460f, 680f)
        val node = Rect(130f, 400f, 430f, 450f)
        assertEquals(Rect(60f, 400f, 660f, 500f), cardLocalRect(card, node, SHARE_CARD_WIDTH.toFloat()))
    }

    @Test
    fun `unknown card width is ignored`() {
        val node = Rect(0f, 0f, 10f, 10f)
        assertEquals(null, cardLocalRect(Rect(0f, 0f, 0f, 0f), node, SHARE_CARD_WIDTH.toFloat()))
        assertEquals(null, cardLocalRect(Rect(0f, 0f, -10f, 0f), node, SHARE_CARD_WIDTH.toFloat()))
    }
}
