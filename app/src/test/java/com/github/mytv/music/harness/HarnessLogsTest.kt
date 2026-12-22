package com.github.mytv.music.harness

import com.github.mytv.music.AppLog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HarnessLogsTest {
    @After
    fun tearDown() {
        AppLog.clear()
    }

    @Test
    fun `app log filters level tag keyword and redacts credentials`() {
        AppLog.clear()
        AppLog.i("Player", "player started")
        AppLog.w("Player", "retry failed token=app-secret")
        AppLog.e("SourceResolver", "source failed")

        val entries = HarnessLogs.appEntries(
            HarnessLogFilter(limit = 10, level = "W", tag = "player", contains = "retry")
        )

        assertEquals(1, entries.size)
        assertEquals("W", entries.single().level)
        assertEquals("Player", entries.single().tag)
        assertFalse(entries.single().message.contains("app-secret"))
        assertTrue(entries.single().message.contains("<redacted>"))
    }

    @Test
    fun `logcat parser keeps only own process and applies filters`() {
        val raw = """
            12-22 10:00:00.123  1234  5678 I Player: started
            12-22 10:00:01.456  1234  5678 W SourceResolver: retry token=log-secret
            12-22 10:00:02.789  9999  5678 E Other: hidden
        """.trimIndent()

        val entries = HarnessLogs.parseLogcat(
            raw = raw,
            filter = HarnessLogFilter(limit = 10, level = "W", contains = "retry"),
            ownPid = 1234,
        )

        assertEquals(1, entries.size)
        assertEquals(1234, entries.single().pid)
        assertEquals(5678, entries.single().tid)
        assertEquals("SourceResolver", entries.single().tag)
        assertFalse(entries.single().message.contains("log-secret"))
        assertTrue(entries.single().message.contains("<redacted>"))
    }

    @Test
    fun `logcat command uses fixed arguments and pid only on supported android`() {
        assertEquals(
            listOf("logcat", "-d", "-v", "threadtime", "--pid=123", "-t", "400", "*:W"),
            logcatArguments(pid = 123, sdkInt = 34, fetchCount = 400, level = "W"),
        )
        assertEquals(
            listOf("logcat", "-d", "-v", "threadtime", "-t", "400", "*:V"),
            logcatArguments(pid = 123, sdkInt = 23, fetchCount = 400, level = "V"),
        )
    }
}
