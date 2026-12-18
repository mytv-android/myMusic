package com.github.mytv.music.ui.karaoke

import com.github.mytv.music.playback.PlaybackClock
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class SongClockTest {
    private val firstItemOffsetUs = 1_000_000_000_000L

    /** 播放页进度每 100ms 报一次、带 ±40ms 的误差；输出时钟按真实的渲染器时间走。 */
    private fun feed(output: PlaybackClock, clock: SongClock, offsetUs: Long, base: Long) {
        output.setRunning(true, base)
        val random = Random(3)
        for (k in 0 until 60) {
            val nanos = base + k * 100_000_000L
            val songUs = 5_000_000L + k * 100_000L
            output.onPosition(offsetUs + songUs, nanos)
            clock.update(songUs / 1000 + random.nextInt(81) - 40, playing = true, nanos = nanos)
        }
    }

    @Test
    fun `song time comes from the output clock and snaps to the first item offset`() {
        val output = PlaybackClock()
        val clock = SongClock(output)
        feed(output, clock, firstItemOffsetUs, System.nanoTime() - 10_000_000_000L)
        val now = System.nanoTime()
        output.onPosition(firstItemOffsetUs + 9_000_000L, now)
        assertEquals(9_000L, clock.at(now))
        // 话筒帧在 30ms 前采的
        assertEquals(8_970L, clock.at(now - 30_000_000L))
    }

    @Test
    fun `a later item offset is estimated from the progress median`() {
        val output = PlaybackClock()
        val clock = SongClock(output)
        val offset = firstItemOffsetUs + 187_654_321L
        feed(output, clock, offset, System.nanoTime() - 10_000_000_000L)
        val now = System.nanoTime()
        output.onPosition(offset + 9_000_000L, now)
        assertTrue("${clock.at(now)}", kotlin.math.abs(clock.at(now) - 9_000L) <= 15)
    }

    @Test
    fun `without an output clock or after a song change it follows the progress`() {
        val fallback = SongClock()
        fallback.update(1_234, playing = false, nanos = 0)
        assertEquals(1_234L, fallback.at(5_000_000_000L))

        val output = PlaybackClock()
        val clock = SongClock(output)
        feed(output, clock, firstItemOffsetUs, System.nanoTime() - 10_000_000_000L)
        clock.resetOffset()
        val now = System.nanoTime()
        clock.update(2_000, playing = false, nanos = now)
        assertEquals(2_000L, clock.at(now))
    }

    @Test
    fun `syllable cuts only come from real word timing`() {
        fun line(vararg words: Pair<Long, Long>) =
            KLine(words.first().first, words.last().second, "", words.map { KWord(it.first, it.second, "字") }, null, true, "")
        val timed = line(1_000L to 1_200L, 1_200L to 1_550L, 1_600L to 1_700L)
        // 均分出来的：各字一样长、首尾相接
        val even = line(3_000L to 3_250L, 3_250L to 3_500L, 3_500L to 3_750L)
        val single = line(5_000L to 6_000L)
        assertArrayEquals(longArrayOf(1_000, 1_200, 1_550, 1_600, 1_700), syllableCuts(listOf(timed, even, single)))
    }
}
