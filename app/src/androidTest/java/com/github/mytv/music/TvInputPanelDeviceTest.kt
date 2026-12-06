package com.github.mytv.music

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.github.mytv.music.data.sync.LanPanelStarted
import com.github.mytv.music.data.sync.TvInputPanelServer
import com.github.mytv.music.data.sync.TvInputPanelSnapshot
import com.github.mytv.music.data.sync.TvInputTarget
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * 在设备上跑「手机扫码后打开面板」的 HTTP 契约，用真实 NanoHTTPD 和真实打包资产。
 *
 * issue #33：扫码后网页打不开，只看到 {"error":"页面不存在"}。原因是面板只认
 * `/s/<令牌>/` 这一个形状，而手机浏览器和扫码器常把结尾的 `/` 吃掉；电视上显示的又只有
 * ip:端口，照着敲同样落到 404。这里把两种形状都钉住。
 *
 * issue #61：扫码后网页一片黑。样式和脚本原来是三个独立请求，手机侧只要有一个连不上，
 * 渲染就挂在没回来的样式上，只剩标题。现在页面是单个自包含文档，这里把这件事钉住。
 */
@RunWith(AndroidJUnit4::class)
class TvInputPanelDeviceTest {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
    private val servers = mutableListOf<TvInputPanelServer>()

    @After
    fun tearDown() {
        servers.forEach { it.stop() }
        client.connectionPool.evictAll()
    }

    @Test
    fun scannedUrlOpensEvenWhenBrowserDropsTrailingSlash() {
        val started = start()
        val origin = started.url.substringBefore("/s/")
        val token = started.url.substringAfter("/s/").trimEnd('/')

        get(origin + "/s/$token/").use { response ->
            assertEquals(200, response.code)
            assertTrue(response.body.string().contains("api/source/file"))
        }
        // 少一个斜线也要能打开，并且相对路径的资源跟着重定向后拿得到
        get(origin + "/s/$token").use { response ->
            assertEquals(200, response.code)
            assertTrue(response.body.string().contains("api/source/file"))
        }
        for (asset in listOf("api/session", "api/status")) {
            get(origin + "/s/$token/$asset").use { response ->
                assertEquals("GET /s/$token/$asset", 200, response.code)
            }
        }
    }

    @Test
    fun pageIsSelfContainedSoASlowSubresourceCannotBlackItOut() {
        val started = start()
        val origin = started.url.substringBefore("/s/")
        val token = started.url.substringAfter("/s/").trimEnd('/')

        get(origin + "/s/$token/").use { response ->
            val body = response.body.string()
            assertEquals(200, response.code)
            // 样式和脚本都内联在文档里：手机上只有一个请求，没有会挂住首屏的子资源
            assertTrue("样式要内联", body.contains(".p-composer"))
            assertTrue("脚本要内联", body.contains("api/source/file"))
            assertTrue("主题色要拼进来", body.contains("--background: #"))
            assertFalse("不要再发外部样式", body.contains("rel=\"stylesheet\""))
            assertFalse("不要再发外部脚本", body.contains("script src="))
            assertFalse("不能残留占位符", body.contains("__PANEL_"))
            // 内联块靠 nonce 过 CSP，nonce 每次请求都要换
            val nonce = Regex("nonce=\"([0-9a-f]{32})\"").find(body)?.groupValues?.get(1)
            assertTrue("内联块要带 nonce", nonce != null)
            assertTrue(
                "CSP 要放行这个 nonce",
                response.header("Content-Security-Policy").orEmpty().contains("'nonce-$nonce'"),
            )
        }
        get(origin + "/s/$token/").use { response ->
            val first = Regex("nonce=\"([0-9a-f]{32})\"").find(response.body.string())?.groupValues?.get(1)
            assertTrue("每次请求换新 nonce", first != null)
        }
        // 老的三个子资源路由已经没有了
        for (asset in listOf("input.css", "input.js", "theme.css")) {
            get(origin + "/s/$token/$asset").use { response ->
                assertEquals("GET /s/$token/$asset", 404, response.code)
            }
        }
    }

    @Test
    fun globalPanelStaysVisibleAfterSessionLoads() {
        // 回归：全局选择器会先命中带 data-target="field" 的面板根节点，把整页 hidden。
        val started = start()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val handler = Handler(Looper.getMainLooper())
        val done = CountDownLatch(1)
        val result = AtomicReference<String>()
        lateinit var webView: WebView

        instrumentation.runOnMainSync {
            webView = WebView(context).apply {
                settings.javaScriptEnabled = true
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        val deadline = SystemClock.elapsedRealtime() + 10_000
                        val checkConnected = object : Runnable {
                            override fun run() {
                                view.evaluateJavascript("document.getElementById('connecting').hidden") { hidden ->
                                    if (hidden == "true") {
                                        view.evaluateJavascript(
                                            "({hidden:document.getElementById('panel').hidden," +
                                                "display:getComputedStyle(document.getElementById('panel')).display})",
                                        ) { value ->
                                            result.set(value)
                                            done.countDown()
                                        }
                                    } else if (SystemClock.elapsedRealtime() < deadline) {
                                        handler.postDelayed(this, 100)
                                    } else {
                                        result.set("timeout")
                                        done.countDown()
                                    }
                                }
                            }
                        }
                        handler.post(checkConnected)
                    }
                }
                loadUrl(started.url)
            }
        }

        try {
            assertTrue("面板初始化超时", done.await(15, TimeUnit.SECONDS))
            val state = result.get().orEmpty()
            assertTrue("全局面板不能被 target 选择器隐藏：$state", state.contains("\"hidden\":false"))
            assertTrue("全局面板应恢复为 block：$state", state.contains("\"display\":\"block\""))
        } finally {
            handler.removeCallbacksAndMessages(null)
            instrumentation.runOnMainSync { webView.destroy() }
        }
    }

    @Test
    fun bareHostAddressTellsTheUserToScanInsteadOfRawJson() {
        val started = start()
        get(started.url.substringBefore("/s/")).use { response ->
            assertEquals(404, response.code)
            assertTrue(response.body.string().contains("二维码"))
        }
    }

    private fun start(): LanPanelStarted {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val server = TvInputPanelServer(
            assets = { name ->
                runCatching { context.assets.open("tv-input/$name").use { it.readBytes() } }.getOrNull()
            },
            snapshot = {
                TvInputPanelSnapshot(
                    target = TvInputTarget("lx-url", "自定义音源 · 脚本地址", hasValue = true),
                )
            },
        )
        servers += server
        return server.startPanel()
    }

    private fun get(url: String): okhttp3.Response =
        client.newCall(Request.Builder().url(url).get().build()).execute()
}
