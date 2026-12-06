package com.github.mytv.music.data

import okhttp3.Call
import okhttp3.MediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class NetworkIoTest {
    @Test
    fun cancelRunsOffCallerThread() {
        val caller = Thread.currentThread()
        val cancelled = CountDownLatch(1)
        var cancelThread: Thread? = null
        val call = Proxy.newProxyInstance(
            Call::class.java.classLoader,
            arrayOf(Call::class.java),
        ) { _, method, _ ->
            if (method.name == "cancel") {
                cancelThread = Thread.currentThread()
                cancelled.countDown()
            }
            null
        } as Call

        NetworkIo.cancel(call)

        assertTrue("取消没有被调度", cancelled.await(5, TimeUnit.SECONDS))
        assertNotNull(cancelThread)
        assertNotEquals(caller, cancelThread)
    }

    @Test
    fun responseCloseRunsOffCallerThread() {
        val caller = Thread.currentThread()
        val closed = CountDownLatch(1)
        var closeThread: Thread? = null
        val source = object : ForwardingSource(Buffer()) {
            override fun close() {
                closeThread = Thread.currentThread()
                super.close()
                closed.countDown()
            }
        }.buffer()
        val body = object : ResponseBody() {
            override fun contentType(): MediaType? = null
            override fun contentLength(): Long = 0L
            override fun source(): BufferedSource = source
        }
        val response = Response.Builder()
            .request(Request.Builder().url("https://example.com/").build())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body)
            .build()

        NetworkIo.close(response)

        assertTrue("关闭没有被调度", closed.await(5, TimeUnit.SECONDS))
        assertNotNull(closeThread)
        assertNotEquals(caller, closeThread)
    }
}
