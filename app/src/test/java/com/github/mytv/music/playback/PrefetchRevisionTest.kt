package com.github.mytv.music.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 预取代次：切网/换档发生在预取进行中时，旧结果晚返回也不能写回队列。 */
class PrefetchRevisionTest {

    @Test
    fun `network change invalidates an in-flight prefetch snapshot`() {
        val revision = PrefetchRevision()
        // 预取开始时取快照
        val snapshot = revision.snapshot()
        // 预取进行中切网：作废当前代次
        revision.invalidate()
        // 旧预取晚返回：不能写回
        assertFalse(revision.isCurrent(snapshot))
        // 切网后重新预取拿到的代次仍然有效
        assertTrue(revision.isCurrent(revision.snapshot()))
    }

    @Test
    fun `multiple invalidations reject every earlier snapshot`() {
        val revision = PrefetchRevision()
        val first = revision.snapshot()
        revision.invalidate()
        val second = revision.snapshot()
        revision.invalidate()
        assertFalse(revision.isCurrent(first))
        assertFalse(revision.isCurrent(second))
    }
}
