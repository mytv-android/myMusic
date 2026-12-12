package com.github.mytv.music

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import com.github.mytv.music.playback.AdjustableLruEvictor
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@UnstableApi
class PlaybackCacheEvictorTest {
    private val dir: File = Files.createTempDirectory("playback-cache").toFile()
    private var cache: SimpleCache? = null

    @After
    fun tearDown() {
        runCatching { cache?.release() }
        dir.deleteRecursively()
    }

    @Test(timeout = 30_000)
    fun cacheStaysUnderLimitWhileFillingManyTracks() {
        val limit = 200_000L
        val evictor = AdjustableLruEvictor(limit)
        val cache = SimpleCache(dir, evictor).also { this.cache = it }

        repeat(20) { index ->
            readThroughCache(cache, "song$index", 60_000)
            assertTrue(
                "cache ${cache.cacheSpace} exceeded limit after song$index",
                cache.cacheSpace <= limit,
            )
        }
        assertTrue(cache.cacheSpace <= limit)
        assertTrue("old keys should be evicted", cache.keys.size < 20)
    }

    @Test(timeout = 30_000)
    fun trackLargerThanLimitDoesNotHang() {
        val limit = 100_000L
        val evictor = AdjustableLruEvictor(limit)
        val cache = SimpleCache(dir, evictor).also { this.cache = it }

        readThroughCache(cache, "big", 400_000)
        readThroughCache(cache, "next", 60_000)
        assertTrue(cache.cacheSpace <= limit + 60_000)
    }

    @Test(timeout = 30_000)
    fun lowDiskSpaceKeepsCacheSmall() {
        // 分区只剩 50KB：缓存要主动让路，不能把存储吃满
        val evictor = AdjustableLruEvictor(400_000) { 50_000 }
        val cache = SimpleCache(dir, evictor).also { this.cache = it }
        repeat(3) { index -> readThroughCache(cache, "song$index", 90_000) }
        assertTrue("cache should yield to free space: ${cache.cacheSpace}", cache.cacheSpace <= 10_000)
    }

    @Test(timeout = 30_000)
    fun loweringLimitEvictsImmediately() {
        val evictor = AdjustableLruEvictor(400_000)
        val cache = SimpleCache(dir, evictor).also { this.cache = it }
        repeat(4) { index -> readThroughCache(cache, "song$index", 90_000) }
        assertTrue(cache.cacheSpace > 200_000)

        evictor.updateMaxBytes(150_000)
        assertTrue("after lowering limit: ${cache.cacheSpace}", cache.cacheSpace <= 150_000)
    }

    private fun readThroughCache(cache: SimpleCache, key: String, size: Int) {
        val factory = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory { FakeDataSource(size) }
        val source = factory.createDataSource()
        try {
            source.open(DataSpec(Uri.parse("https://example.test/audio/$key")))
            val buffer = ByteArray(16 * 1024)
            while (source.read(buffer, 0, buffer.size) != C.RESULT_END_OF_INPUT) {
                // drain
            }
        } finally {
            source.close()
        }
    }

    private class FakeDataSource(private val size: Int) : DataSource {
        private var position = 0L
        private var opened = false

        override fun addTransferListener(transferListener: TransferListener) = Unit

        override fun open(dataSpec: DataSpec): Long {
            position = dataSpec.position
            opened = true
            return size - position
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            check(opened)
            if (position >= size) return C.RESULT_END_OF_INPUT
            val count = minOf(length.toLong(), size - position).toInt()
            for (i in 0 until count) buffer[offset + i] = (position + i).toByte()
            position += count
            return count
        }

        override fun getUri(): Uri? = null

        override fun close() {
            opened = false
        }
    }
}
