package com.github.mytv.music

import com.github.mytv.music.data.sync.PanelPorts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket

/** 网页面板端口：默认端口被占用时顺延，释放后还能回到默认端口。 */
class PanelPortsTest {
    @Test
    fun `默认端口被占用时顺延到空闲端口`() {
        val preferred = PanelPorts.acquire()
        PanelPorts.release(preferred)
        if (preferred == 0) return // 本机连默认端口都排不上，跳过

        ServerSocket().use { occupied ->
            occupied.reuseAddress = true
            occupied.bind(InetSocketAddress(preferred))

            val next = PanelPorts.acquire()
            try {
                assertNotEquals(preferred, next)
            } finally {
                PanelPorts.release(next)
            }
        }
    }

    @Test
    fun `释放后重新分配回到同一个端口`() {
        val first = PanelPorts.acquire()
        PanelPorts.release(first)
        val second = PanelPorts.acquire()
        try {
            assertEquals(first, second)
        } finally {
            PanelPorts.release(second)
        }
    }
}
