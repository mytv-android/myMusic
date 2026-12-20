package com.github.mytv.music.ui.local

import com.github.mytv.music.data.cloud.CloudProvider
import com.github.mytv.music.data.local.LocalIndex
import org.junit.Assert.assertEquals
import org.junit.Test

class CloudEntrySummaryTest {
    @Test
    fun `cloud tile summary reports connected provider count`() {
        assertEquals("未连接", cloudEntrySummary(LocalIndex()))
        assertEquals("已连接 1 个云盘", cloudEntrySummary(LocalIndex(clouds = setOf(CloudProvider.NeteaseCloud))))
        assertEquals(
            "已连接 3 个云盘",
            cloudEntrySummary(LocalIndex(clouds = CloudProvider.entries.toSet())),
        )
    }

    @Test
    fun `narrow cloud tile only shows the count`() {
        assertEquals("未连接", cloudEntryShort(LocalIndex()))
        assertEquals("1 个", cloudEntryShort(LocalIndex(clouds = setOf(CloudProvider.WebDav))))
        assertEquals("2 个", cloudEntryShort(LocalIndex(clouds = setOf(CloudProvider.WebDav, CloudProvider.QqCloud))))
    }
}
