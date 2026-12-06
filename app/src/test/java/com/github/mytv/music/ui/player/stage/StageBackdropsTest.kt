package com.github.mytv.music.ui.player.stage

import androidx.compose.ui.graphics.Color
import com.materialkolor.ktx.toHct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Folia 通用背景的几何层（GeometricBackground.tsx、GeometricBackground.css @a82d000d）：
 * 抽签区间、CSS 关键帧的进度语义和漂移/上升的数值。
 */
class StageBackdropsTest {

    @Test
    fun specIsDeterministicPerSong() {
        val a = geometricBackdropSpec("song:one")
        val b = geometricBackdropSpec("song:one")
        val c = geometricBackdropSpec("song:two")
        assertEquals(a.shapes.size, b.shapes.size)
        a.shapes.indices.forEach { i ->
            assertEquals(a.shapes[i].kind, b.shapes[i].kind)
            assertEquals(a.shapes[i].x, b.shapes[i].x, 0f)
            assertEquals(a.shapes[i].size, b.shapes[i].size, 0f)
        }
        // 不同歌曲换一套图形；换歌重新抽签是上游的行为
        val differs = a.shapes.indices.any { i ->
            a.shapes[i].kind != c.shapes[i].kind ||
                a.shapes[i].x != c.shapes[i].x ||
                a.shapes[i].y != c.shapes[i].y
        }
        assertTrue(differs)
    }

    @Test
    fun specUsesTheUpstreamRanges() {
        val spec = geometricBackdropSpec("seed")
        assertEquals(15, spec.shapes.size)
        assertEquals(20, spec.particles.size)
        for (s in spec.shapes) {
            assertTrue(s.x in 0f..100f)
            assertTrue(s.y in 0f..100f)
            assertTrue(s.size in 40f..140f)
            assertTrue(s.durationS in 30f..60f)
            assertTrue(s.delayS in 0f..5f)
            assertTrue(s.opacity in 0.11f..0.19f)
            assertTrue(s.rotation in 0f..360f)
        }
        for (p in spec.particles) {
            assertTrue(p.size in 1f..5f)
            assertTrue(p.left in 0f..100f)
            assertTrue(p.top in 0f..100f)
            assertTrue(p.opacity in 0f..0.3f)
            assertTrue(p.durationS in 15f..35f)
            assertTrue(p.delayS in 0f..10f)
        }
    }

    @Test
    fun delayHoldsTheFirstFrame() {
        // animation-delay + fill-mode backwards：延迟结束前停在第 0 帧
        assertEquals(0f, animationProgress(0f, 2f, 30f), 0f)
        assertEquals(0f, animationProgress(1.9f, 2f, 30f), 0f)
        assertEquals(0.1f / 30f, animationProgress(2.1f, 2f, 30f), 1e-6f)
        // 循环：一圈之后回到起点
        assertEquals(animationProgress(2.1f, 2f, 30f), animationProgress(32.1f, 2f, 30f), 1e-4f)
    }

    @Test
    fun driftFollowsTheCssKeyframes() {
        val forward = geometricDrift(0f, reverse = false)
        assertEquals(-15f, forward.x, 0f)
        assertEquals(30f, forward.y, 0f)
        val half = geometricDrift(0.5f, reverse = false)
        assertEquals(15f, half.x, 0f)
        assertEquals(-30f, half.y, 0f)
        val looped = geometricDrift(1f, reverse = false)
        assertEquals(forward.x, looped.x, 0f)
        assertEquals(forward.y, looped.y, 0f)
        // reverse 把方向翻过来
        assertEquals(15f, geometricDrift(0f, reverse = true).x, 0f)
        assertEquals(-30f, geometricDrift(0f, reverse = true).y, 0f)
    }

    @Test
    fun solidUsesTheCoverHueAtADarkTone() {
        val cover = Color(0xFFD32F2F)
        val solid = solidBackdropColor(cover)
        assertEquals(20.0, solid.toHct().tone, 0.5)
        assertEquals(cover.toHct().hue, solid.toHct().hue, 1.0)
        // 没有封面色时回到主题底色
        assertEquals(Color(LatentTuning.BACKGROUND), solidBackdropColor(null))
    }

    @Test
    fun riseFadesInAndOut() {
        assertEquals(0f, geometricRiseOpacity(0f, 0.2f), 0f)
        assertEquals(0.2f, geometricRiseOpacity(0.5f, 0.2f), 0f)
        assertEquals(0f, geometricRiseOpacity(1f, 0.2f), 0f)
        assertNotEquals(0f, geometricRiseOpacity(0.25f, 0.2f), 0f)
    }
}
