package com.github.mytv.music.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.Response

/**
 * OkHttp 的取消和关闭最终可能走到 socket 关闭（TLS 还会写 close_notify），不能在主线程做。
 * 这里只承接这种即发即弃的短清理；普通请求的读取仍由各自的 IO / 回调线程负责。
 */
internal object NetworkIo {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun cancel(call: Call) {
        scope.launch { runCatching { call.cancel() } }
    }

    fun close(response: Response) {
        scope.launch { runCatching { response.close() } }
    }
}
