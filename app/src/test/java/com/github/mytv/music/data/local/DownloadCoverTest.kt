package com.github.mytv.music.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DownloadCoverTest {
    private fun tempDir(): File = Files.createTempDirectory("cover").toFile()

    @Test
    fun sidecarMatchesSameBaseNameOnly() {
        val directory = tempDir()
        val audio = File(directory, "晴天-周杰伦[qq].mp3").apply { writeBytes(byteArrayOf(1)) }
        File(directory, "晴天-周杰伦[qq].jpg").writeBytes(byteArrayOf(2))
        File(directory, "晴天-周杰伦[qq].lrc").writeText("[ti:晴天]")
        File(directory, "七里香-周杰伦[qq].webp").writeBytes(byteArrayOf(3))
        File(directory, "晴天 (Live)-周杰伦[qq].jpg").writeBytes(byteArrayOf(4))

        assertEquals("晴天-周杰伦[qq].jpg", DownloadCover.sidecarOf(audio)?.name)

        DownloadCover.deleteSidecar(audio)
        assertNull(DownloadCover.sidecarOf(audio))
        // 只删这首歌的封面：歌词和别的歌的封面都不动
        assertTrue(File(directory, "晴天-周杰伦[qq].lrc").isFile)
        assertTrue(File(directory, "七里香-周杰伦[qq].webp").isFile)
        assertTrue(File(directory, "晴天 (Live)-周杰伦[qq].jpg").isFile)
    }

    @Test
    fun recognisesFormatByMagicBytes() {
        assertEquals("jpg", DownloadCover.extensionOf(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(8)))
        assertEquals("png", DownloadCover.extensionOf(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)))
        assertEquals("webp", DownloadCover.extensionOf("RIFF\u0000\u0000\u0000\u0000WEBP".toByteArray(Charsets.ISO_8859_1)))
        assertEquals("gif", DownloadCover.extensionOf("GIF89a".toByteArray()))
        // CDN 的 403 页面、地里捡的怪字节都不该被当成图片落盘
        assertNull(DownloadCover.extensionOf("<html>403</html>".toByteArray()))
    }
}
