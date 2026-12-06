package com.github.mytv.music.playback

/**
 * 在途预取的代次。网络、音质或队列尾部变化时 [invalidate]，预取开始时取 [snapshot]，
 * 写回前用 [isCurrent] 核对；晚到的旧结果直接丢弃，不会用旧网络的档位地址覆盖新状态。
 */
class PrefetchRevision {
    @Volatile
    private var revision = 0L

    fun snapshot(): Long = revision

    fun invalidate() {
        revision++
    }

    fun isCurrent(snapshot: Long): Boolean = snapshot == revision
}
