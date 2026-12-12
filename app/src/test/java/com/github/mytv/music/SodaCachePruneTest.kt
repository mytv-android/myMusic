package com.github.mytv.music

import com.github.mytv.music.data.native.SodaProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SodaCachePruneTest {
    @Test
    fun prunesOldestFilesOverFileLimit() {
        val dir = Files.createTempDirectory("soda-cache").toFile()
        try {
            val files = (0 until 30).map { index ->
                File(dir, "soda-stream-$index-$index.m4a").apply {
                    writeBytes(ByteArray(10))
                    setLastModified(index * 1_000L)
                }
            }

            SodaProvider.pruneSodaCache(dir)

            val remaining = dir.listFiles().orEmpty().map { it.name }.toSet()
            assertEquals(SodaProvider.SODA_CACHE_FILE_LIMIT, remaining.size)
            (0 until 6).forEach { index ->
                assertFalse("oldest file ${files[index].name} should be pruned", files[index].name in remaining)
            }
            assertTrue(files.last().name in remaining)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun neverDeletesProtectedActiveFile() {
        val dir = Files.createTempDirectory("soda-cache-active").toFile()
        try {
            val files = (0 until 30).map { index ->
                File(dir, "soda-stream-$index-$index.m4a").apply {
                    writeBytes(ByteArray(10))
                    setLastModified(index * 1_000L)
                }
            }
            // 最旧的一份标成正在播放
            SodaProvider.pruneSodaCache(dir, setOf(files.first().absolutePath))

            val remaining = dir.listFiles().orEmpty().map { it.name }.toSet()
            assertTrue("active file must survive", files.first().name in remaining)
            assertEquals(SodaProvider.SODA_CACHE_FILE_LIMIT, remaining.size)
        } finally {
            dir.deleteRecursively()
        }
    }
}
