package com.github.mytv.music.data.sync

import java.net.InetSocketAddress
import java.net.ServerSocket

/**
 * 局域网网页面板的端口分配。
 *
 * 端口不写死：优先用默认端口 [PREFERRED]，被其它应用占用、或已被本进程的另一个面板占用时
 * 从默认值往后顺延；连续 [SCAN_LIMIT] 个都不可用就返回 0，交给系统分配空闲端口
 * （NanoHTTPD 起好后用实际监听端口拼地址，二维码不依赖固定端口）。
 * 这里只做「bind 探测 + 进程内去重」，真正 bind 时的竞态仍由面板 start 的异常和界面上的重试兜底。
 */
internal object PanelPorts {
    /** 网页面板默认端口。手机扫码直接拿完整地址，端口只在可用时保持稳定。 */
    const val PREFERRED = 9978

    /** 顺延探测的端口数：连续这么多都被占用才交给系统分配。 */
    private const val SCAN_LIMIT = 20

    /** 本进程已经分出去的面板端口，避免两个面板顺延到同一个端口。 */
    private val allocated = mutableSetOf<Int>()

    @Synchronized
    fun acquire(preferred: Int = PREFERRED): Int {
        for (port in preferred until preferred + SCAN_LIMIT) {
            if (port in allocated) continue
            if (isFree(port)) {
                allocated += port
                return port
            }
        }
        return 0
    }

    @Synchronized
    fun release(port: Int) {
        if (port != 0) allocated -= port
    }

    private fun isFree(port: Int): Boolean = try {
        ServerSocket().use { socket ->
            // 和服务端一致开启地址复用：上一个进程留下的 TIME_WAIT 不应把端口判成占用
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(port))
        }
        true
    } catch (_: Exception) {
        false
    }
}
