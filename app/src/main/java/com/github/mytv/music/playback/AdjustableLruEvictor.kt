package com.github.mytv.music.playback

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import java.util.TreeSet

/**
 * 和 LeastRecentlyUsedCacheEvictor 一样按最近使用淘汰，但上限可以在运行中调整：
 * 设置里改了播放缓存上限后立即生效，不需要重建 SimpleCache。
 *
 * 另外还会看分区剩余空间：缓存文件随时可以删，整机快满时自动多退一些，
 * 不能让播放缓存把存储吃到写不进文件——那会儿播放器连直连取流都没法回落。
 */
@UnstableApi
class AdjustableLruEvictor(
    maxBytes: Long,
    /** 缓存所在分区的剩余字节数。默认不启用（用于单测/没有分区信息时）。 */
    private val freeBytes: () -> Long = { Long.MAX_VALUE },
) : CacheEvictor {
    @Volatile
    var maxBytes: Long = maxBytes
        private set

    private val spans = TreeSet<CacheSpan> { a, b ->
        val byTime = a.lastTouchTimestamp.compareTo(b.lastTouchTimestamp)
        if (byTime != 0) byTime else a.compareTo(b)
    }
    private var currentSize = 0L
    private var cache: Cache? = null

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() = Unit

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != androidx.media3.common.C.LENGTH_UNSET.toLong()) evict(cache, length)
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        this.cache = cache
        spans.add(span)
        currentSize += span.length
        evict(cache, 0)
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        spans.remove(span)
        currentSize -= span.length
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        onSpanRemoved(cache, oldSpan)
        onSpanAdded(cache, newSpan)
    }

    /** 调低上限时立刻按最近使用淘汰多出的部分。在 IO 线程调用。 */
    fun updateMaxBytes(value: Long) {
        maxBytes = value
        // SimpleCache 的方法都在它自身上加锁，回调也在锁内，这里同样持锁，避免和播放线程同时改 spans
        cache?.let { target -> synchronized(target) { evict(target, 0) } }
    }

    private fun evict(cache: Cache, required: Long) {
        val limit = currentLimit()
        while (currentSize + required > limit && spans.isNotEmpty()) {
            cache.removeSpan(spans.first())
        }
    }

    /**
     * 生效上限 = min(设置的上限, 缓存占用 + 分区剩余 - 保留余量)。
     * 缓存本身可以随时删，所以「占用 + 剩余」就是这台设备还能给缓存用的总量；
     * 分区快满时这个值会小于设置值，先淘汰旧缓存把空间让出来。
     */
    private fun currentLimit(): Long {
        val free = runCatching { freeBytes() }.getOrDefault(Long.MAX_VALUE)
        // 取不到剩余空间（0/异常）时按「不知道」处理，别把整个缓存清空
        if (free <= 0L || free == Long.MAX_VALUE) return maxBytes
        val available = currentSize + free - MIN_FREE_SPACE_BYTES
        return minOf(maxBytes, available.coerceAtLeast(0L))
    }

    private companion object {
        /** 分区至少留这么多给系统、下载和其它缓存；再往下播放写缓存就会开始失败。 */
        const val MIN_FREE_SPACE_BYTES = 128L * 1024 * 1024
    }
}
