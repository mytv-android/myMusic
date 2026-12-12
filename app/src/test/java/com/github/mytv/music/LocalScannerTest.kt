package com.github.mytv.music

import com.github.mytv.music.data.local.LocalScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalScannerTest {
    /** 应用内文件夹选择器选的目录：路径映射成媒体库 RELATIVE_PATH 那段，U 盘根目录是空串。 */
    @Test
    fun volumeRelativePathsMatchMediaStore() {
        assertEquals("Music", LocalScanner.volumeRelativePath("/storage/XXXX-XXXX/Music"))
        assertEquals("Music/Rock", LocalScanner.volumeRelativePath("/storage/XXXX-XXXX/Music/Rock/"))
        assertEquals("", LocalScanner.volumeRelativePath("/storage/XXXX-XXXX"))
        assertEquals("", LocalScanner.volumeRelativePath("/storage/XXXX-XXXX/"))
        assertEquals("Music", LocalScanner.volumeRelativePath("/storage/emulated/0/Music"))
        assertEquals("", LocalScanner.volumeRelativePath("/storage/emulated/0"))
        // 认不出的挂载点按卷根处理
        assertEquals("", LocalScanner.volumeRelativePath("/mnt/media_rw/XXXX/Music"))
    }

    @Test
    fun audioDetectionByExtensionAndMime() {
        assertTrue(LocalScanner.isAudio("a.mp3", ""))
        assertTrue(LocalScanner.isAudio("a.flac", "application/octet-stream"))
        assertTrue(LocalScanner.isAudio("a.m4a", "video/mp4"))
        assertTrue(LocalScanner.isAudio("a.ogg", "audio/ogg"))
        assertFalse(LocalScanner.isAudio("playlist.m3u", "audio/x-mpegurl"))
        assertFalse(LocalScanner.isAudio("cover.jpg", "image/jpeg"))
    }
}
